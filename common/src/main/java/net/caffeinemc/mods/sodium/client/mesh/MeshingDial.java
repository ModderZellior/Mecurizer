package net.caffeinemc.mods.sodium.client.mesh;

import net.caffeinemc.mods.sodium.client.MercurizerBenchmarkResult;
import net.caffeinemc.mods.sodium.client.MercurizerBottleneck;
import net.caffeinemc.mods.sodium.client.MercurizerCapabilities;
import net.caffeinemc.mods.sodium.client.MercurizerTuning;
import net.caffeinemc.mods.sodium.client.MercurizerVulkanDeviceInfo;
import net.caffeinemc.mods.sodium.client.MercurizerVulkanProbe;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Decides per section whether merging its faces pays off on this GPU. Merging saves vertices, but every pixel
 * of a merged face runs the longer shader path. The startup GPU probe measures both, and the section knows how
 * many faces it saves and how far away it is, so the screen space it covers follows from the field of view.
 * Far sections cover few pixels, so merging pays off there first.
 */
public final class MeshingDial {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mercurizer");

    // share of a section's square on screen its visible faces fill, terrain is seen at a slant and partly hidden
    private static final double COVER = 0.5;
    // merging only when it saves clearly more than it costs, the model is rough
    private static final double MARGIN = 1.25;
    // what a section full of open ground saves, for where merging can start at all
    private static final double BEST_SAVED_FACES = 250;
    // A view at render distance 16 holds around two million faces and merging saves about a quarter of them. Below
    // 1 ns per face that's under half a millisecond per frame, too little to show next to what merging costs the
    // CPU: an RTX 5070 at 0.2 ns gained nothing, an Intel UHD at about 11 ns gained 18%.
    private static final double MIN_NS_PER_FACE = 1.0;

    // without probe numbers (no GPU timers): an RX 550 at 570k to 670k triangles/ms gained 2-4% with everything
    // merged, a GTX 1650 at 1.2M gained nothing
    private static final double FULL_BELOW_TRIANGLES = 600_000;
    private static final double NONE_ABOVE_TRIANGLES = 1_400_000;
    private static final double MIN_USEFUL_LEVEL = 0.15;

    private static volatile double pixelsPerRadian = 600;
    private static boolean logged;

    private static final AtomicLong mergedSections = new AtomicLong();
    private static final AtomicLong plainSections = new AtomicLong();
    private static final AtomicLong sectionNs = new AtomicLong();
    private static final AtomicLong mergeNs = new AtomicLong();
    private static final AtomicLong deferred = new AtomicLong();
    private static final AtomicLong faces = new AtomicLong();
    private static final AtomicLong quads = new AtomicLong();
    private static long gpuSamples, allSamples, lastSample;

    private MeshingDial() {
    }

    /** Extra GPU time per pixel of a merged face, or 0 without probe numbers. */
    private static double nsPerPixel() {
        MercurizerBenchmarkResult result = MercurizerTuning.getLastResult();
        return result != null && result.trianglesPerMs > 0 ? result.mergeShaderNsPerMpx / 1_000_000.0 : 0;
    }

    /** GPU time of one face, two triangles. */
    private static double nsPerFace() {
        MercurizerBenchmarkResult result = MercurizerTuning.getLastResult();
        return result != null && result.trianglesPerMs > 0 ? 2_000_000.0 / result.trianglesPerMs : 0;
    }

    public static boolean hasProbe() {
        return nsPerPixel() > 0 && nsPerFace() > 0;
    }

    /** Render thread, every frame: how many pixels one radian of view spans at the current window and FOV. */
    public static void updateView(Minecraft mc) {
        int height = mc.getWindow().getHeight();
        double fov = Math.toRadians(mc.options.fov().get());
        if (height > 0 && fov > 0) pixelsPerRadian = height / (2 * Math.tan(fov / 2));
    }

    /**
     * The distance in sections beyond which a section saving {@code saved} of its {@code kept} merged faces pays off.
     * A section {@code d} sections away spans about 1/d radians.
     */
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

    /**
     * Where merging starts, in sections from the camera. With probe numbers that's where the best possible section
     * pays off, every section beyond decides for itself.
     */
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
        return Math.max(1, (int) Math.round(distance - l * (distance - distance / 8.0)));
    }

    private static double baseLevel() {
        MercurizerCapabilities caps = MercurizerCapabilities.getCached();
        if (caps != null && caps.isIntegratedGpu()) return 1;
        if (caps == null) {
            // under Vulkan the OpenGL info is missing, the Vulkan device check knows the type instead
            MercurizerVulkanDeviceInfo vkInfo = MercurizerVulkanProbe.probe();
            if (vkInfo != null && vkInfo.isIntegrated) return 1;
        }
        MercurizerBenchmarkResult result = MercurizerTuning.getLastResult();
        if (result == null || result.trianglesPerMs <= 0) return 0;
        return Math.max(0, Math.min(1, (NONE_ABOVE_TRIANGLES - result.trianglesPerMs) / (NONE_ABOVE_TRIANGLES - FULL_BELOW_TRIANGLES)));
    }

    /** Builder threads, once per section that was offered for merging. */
    public static void recordSection(boolean merged, long totalNs, long mergingNs, int faceCount, int quadCount) {
        (merged ? mergedSections : plainSections).incrementAndGet();
        sectionNs.addAndGet(totalNs);
        mergeNs.addAndGet(mergingNs);
        faces.addAndGet(faceCount);
        quads.addAndGet(quadCount);
    }

    public static void recordDeferred() {
        deferred.incrementAndGet();
    }

    /** Render thread, every frame, for the report: how often the GPU was what held the frame back. */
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
                        + "%d deferred while loading, merging took %s of their build time, faces saved %s, GPU bound %s",
                model, MercurizerMeshing.getVanillaRadius(), mergedSections.get(), plainSections.get(), deferred.get(),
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
