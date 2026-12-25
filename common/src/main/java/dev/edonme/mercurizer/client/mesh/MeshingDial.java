package dev.edonme.mercurizer.client.mesh;

import dev.edonme.mercurizer.client.MercurizerBenchmarkResult;
import dev.edonme.mercurizer.client.MercurizerBottleneck;
import dev.edonme.mercurizer.client.MercurizerCapabilities;
import dev.edonme.mercurizer.client.MercurizerTuning;
import dev.edonme.mercurizer.client.MercurizerVulkanDeviceInfo;
import dev.edonme.mercurizer.client.MercurizerVulkanProbe;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

public final class MeshingDial {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mercurizer");

    private static final double COVER = 0.5;
    private static final double MARGIN = 1.25;
    private static final double BEST_SAVED_FACES = 250;
    private static final double MIN_NS_PER_FACE = 1.0;
    // far merging means more rebuilds, which only pays off where triangles are expensive: 6.8 on UHD Graphics, 1.6 on a GTX 1650
    private static final double FAR_NS_PER_FACE = 3;

    private static final double FULL_BELOW_TRIANGLES = 600_000;
    private static final double NONE_ABOVE_TRIANGLES = 1_400_000;
    private static final double MIN_USEFUL_LEVEL = 0.15;
    private static final int START_WITHOUT_PROBE = 5;

    private static volatile double pixelsPerRadian = 600;
    private static boolean logged;

    private static final AtomicLong mergedSections = new AtomicLong();
    private static final AtomicLong plainSections = new AtomicLong();
    private static final AtomicLong sectionNs = new AtomicLong();
    private static final AtomicLong mergeNs = new AtomicLong();
    private static final AtomicLong faces = new AtomicLong();
    private static final AtomicLong quads = new AtomicLong();
    private static long gpuSamples, allSamples, lastSample;

    private MeshingDial() {
    }

    private static double nsPerPixel() {
        MercurizerBenchmarkResult result = MercurizerTuning.getLastResult();
        return result != null && result.trianglesPerMs > 0 ? result.mergeShaderNsPerMpx / 1_000_000.0 : 0;
    }

    private static double nsPerFace() {
        MercurizerBenchmarkResult result = MercurizerTuning.getLastResult();
        return result != null && result.trianglesPerMs > 0 ? 2_000_000.0 / result.trianglesPerMs : 0;
    }

    public static boolean hasProbe() {
        return nsPerPixel() > 0 && nsPerFace() > 0;
    }

    public static boolean isFarMergingUseful() {
        return !hasProbe() || nsPerFace() >= FAR_NS_PER_FACE;
    }

    public static void updateView(Minecraft mc) {
        int height = mc.getWindow().getHeight();
        double fov = Math.toRadians(mc.options.fov().get());
        if (height > 0 && fov > 0) pixelsPerRadian = height / (2 * Math.tan(fov / 2));
    }

    public static double payoffDistance(int saved, int kept, int allFaces) {
        if (saved <= 0 || kept <= 0) return Double.MAX_VALUE;
        double share = allFaces > 0 ? (double) kept / allFaces : 1;
        double cost = COVER * share * nsPerPixel() * MARGIN;
        return pixelsPerRadian * Math.sqrt(cost / (saved * nsPerFace()));
    }

    public static boolean isUseful() {
        if (hasProbe()) {
            return nsPerFace() >= MIN_NS_PER_FACE
                    && payoffDistance((int) BEST_SAVED_FACES, 1, 1) < Minecraft.getInstance().options.getEffectiveRenderDistance();
        }
        return baseLevel() >= MIN_USEFUL_LEVEL;
    }

    public static int startRadius(int distance) {
        if (hasProbe()) {
            double best = payoffDistance((int) BEST_SAVED_FACES, 1, 1);
            if (!logged) {
                logged = true;
                LOGGER.info("[Mercurizer] Face merging pays off from {} sections out on this GPU ({} ns per face, {} ns per Mpx on merged faces)",
                        fmt(best), fmt(nsPerFace()), fmt(nsPerPixel() * 1_000_000));
            }
            return (int) Math.max(1, Math.min(distance, Math.ceil(best)));
        }
        double l = Math.max(MIN_USEFUL_LEVEL, baseLevel());
        int start = (int) Math.round(distance - l * (distance - distance / 8.0));
        return Math.max(1, Math.min(distance, Math.max(START_WITHOUT_PROBE, start)));
    }

    private static double baseLevel() {
        MercurizerCapabilities caps = MercurizerCapabilities.getCached();
        if (caps != null && caps.isIntegratedGpu()) return 1;
        if (caps == null) {
            MercurizerVulkanDeviceInfo vkInfo = MercurizerVulkanProbe.probe();
            if (vkInfo != null && vkInfo.isIntegrated) return 1;
        }
        MercurizerBenchmarkResult result = MercurizerTuning.getLastResult();
        if (result == null || result.trianglesPerMs <= 0) return 0;
        return Math.max(0, Math.min(1, (NONE_ABOVE_TRIANGLES - result.trianglesPerMs) / (NONE_ABOVE_TRIANGLES - FULL_BELOW_TRIANGLES)));
    }

    public static void recordSection(boolean merged, long totalNs, long mergingNs, int faceCount, int quadCount) {
        (merged ? mergedSections : plainSections).incrementAndGet();
        sectionNs.addAndGet(totalNs);
        mergeNs.addAndGet(mergingNs);
        faces.addAndGet(faceCount);
        quads.addAndGet(quadCount);
    }

    public static void sample() {
        long now = System.nanoTime();
        if (now - lastSample < 1_000_000_000L) return;
        lastSample = now;
        MercurizerBottleneck.Kind kind = MercurizerBottleneck.getKind();
        if (kind == MercurizerBottleneck.Kind.UNKNOWN) return;
        allSamples++;
        if (kind == MercurizerBottleneck.Kind.GPU) gpuSamples++;
    }

    public static String describe() {
        long ns = sectionNs.get();
        long f = faces.get();
        String model = hasProbe()
                ? String.format(Locale.ROOT, "%s ns per face, %s ns per Mpx on merged faces", fmt(nsPerFace()), fmt(nsPerPixel() * 1_000_000))
                : String.format(Locale.ROOT, "no probe numbers, curve %s", fmt(baseLevel()));
        return String.format(Locale.ROOT, "%s, merging from %d sections, since start: %d sections merged, %d kept plain because merging wouldn't pay, "
                        + "merging took %s of their build time, faces saved %s, GPU bound %s",
                model, MercurizerMeshing.getVanillaRadius(), mergedSections.get(), plainSections.get(),
                pct(ns > 0 ? (double) mergeNs.get() / ns : 0), pct(f > 0 ? 1.0 - (double) quads.get() / f : 0),
                pct(allSamples > 0 ? (double) gpuSamples / allSamples : 0));
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    private static String pct(double v) {
        return String.format(Locale.ROOT, "%.0f%%", v * 100);
    }
}
