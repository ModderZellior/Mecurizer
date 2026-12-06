package net.caffeinemc.mods.sodium.client;

import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;

public final class MercurizerTuning {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mercurizer");

    private static volatile MercurizerBenchmarkResult lastResult = null;
    private static volatile MercurizerBenchmarkResult latestRaw = null;

    private static final long REFINEMENT_WINDOW_NS = 120_000_000_000L;
    private static final int REFINEMENT_SAMPLES = 10;
    private static final float PLATEAU_TOLERANCE = 0.05f;
    private static final int PLATEAU_WINDOW = 3;

    private static volatile float baseUploadFraction = 0.25f;
    private static volatile long baseMinUploadBudgetNs = 500_000L;
    private static volatile long textureAnimThresholdNs = Long.MAX_VALUE;
    private static volatile MercurizerBenchmarkResult appliedResult = null;
    private static volatile File appliedGameDirectory = null;

    public static void setLatestRaw(MercurizerBenchmarkResult r) { latestRaw = r; }
    public static MercurizerBenchmarkResult getLatestRaw() { return latestRaw; }
    public static MercurizerBenchmarkResult getLastResult() { return lastResult; }
    public static float getBaseUploadFraction() {
        Float percent = MercurizerConfig.get().uploadFractionPercent;
        return percent != null ? percent / 100f : baseUploadFraction;
    }

    public static long getBaseMinUploadBudgetNs() {
        Float ms = MercurizerConfig.get().minUploadBudgetMs;
        return ms != null ? (long) (ms * 1_000_000L) : baseMinUploadBudgetNs;
    }

    public static long getTextureAnimThresholdNs() {
        Integer ms = MercurizerConfig.get().textureAnimThresholdMs;
        if (ms == null) return textureAnimThresholdNs;
        return ms > MercurizerConfig.TEXTURE_THRESHOLD_MAX_MS ? Long.MAX_VALUE : ms * 1_000_000L;
    }

    public static float getUploadFraction() {
        MercurizerConfig.Values config = MercurizerConfig.get();
        float f = getBaseUploadFraction();
        if (MercurizerRuntimePolicy.hasTestChange(MercurizerRuntimePolicy.HELD_UPLOAD)) return f;
        if (MercurizerConfig.isEnabled(config.antiStutter) && MercurizerFrameTracker.isRecovering()) f *= 0.50f;
        Minecraft mc = Minecraft.getInstance();
        if (MercurizerConfig.isEnabled(config.vsyncConservative)
                && mc != null && Boolean.TRUE.equals(mc.options.enableVsync().get())) {
            f *= 0.80f;
        }
        // on phones every round that dropped below the measured share lost the whole gain while flying
        if (MercurizerMobile.isMobile()) return Math.max(f, getBaseUploadFraction());
        return f;
    }

    public static long getMinUploadBudgetNs() {
        MercurizerConfig.Values config = MercurizerConfig.get();
        if (config.minUploadBudgetMs != null) return (long) (config.minUploadBudgetMs * 1_000_000L);
        if (MercurizerRuntimePolicy.hasTestChange(MercurizerRuntimePolicy.HELD_UPLOAD)) return MercurizerFrameTracker.getConfiguredBudgetNs();
        if (!MercurizerConfig.isEnabled(config.dynamicUploadScaling)) return MercurizerFrameTracker.getConfiguredBudgetNs();
        return MercurizerFrameTracker.getUploadBudgetNs();
    }

    public static float getBenchmarkUploadFraction() { return baseUploadFraction; }
    public static long getBenchmarkMinUploadBudgetNs() { return MercurizerFrameTracker.getConfiguredBudgetNs(); }
    public static long getBenchmarkTextureAnimThresholdNs() { return textureAnimThresholdNs; }
    public static MercurizerBenchmarkResult getAppliedResult() { return appliedResult; }

    public static void reapply() {
        MercurizerBenchmarkResult benchmark = appliedResult;
        if (benchmark == null) return;
        MercurizerBenchmarkResult current = lastResult;
        apply(benchmark, appliedGameDirectory, false);
        if (current != null && current.isRefined && !MercurizerConfig.hasMeasurementOverrides()) {
            lastResult = current;
        }
    }

    public static void apply(MercurizerBenchmarkResult result, File gameDirectory) {
        apply(result, gameDirectory, true);
    }

    private static void apply(MercurizerBenchmarkResult benchmark, File gameDirectory, boolean announce) {
        if (benchmark == null) return;
        lastResult = benchmark;
        appliedResult = benchmark;
        appliedGameDirectory = gameDirectory;
        MercurizerBenchmarkResult result = MercurizerConfig.withMeasurementOverrides(benchmark);

        if (result.isLowConfidence) {
            LOGGER.warn("[Mercurizer] Low confidence benchmark result (high variance) — tuning may be inaccurate");
        }

        double largeBw = result.bufferUploadBandwidthMBps;
        double smallBw = result.smallBufferUploadBandwidthMBps;
        double cpuMOps = result.cpuThroughputMOpsPerSec;
        int cores = result.availableProcessors;

        boolean hasGpu = largeBw > 0 && smallBw > 0;

        float uploadFraction;
        long uploadBudgetNs;
        long minUploadBudgetNs;

        if (!hasGpu) {
            uploadFraction = Math.min(0.40f, 0.20f + (float)(cpuMOps / 500.0) * 0.10f);
            uploadBudgetNs = 3_000_000L;
            minUploadBudgetNs = 500_000L;
        } else {
            uploadFraction = (float) Math.min(0.50f, Math.max(0.10f, largeBw / 10_000.0));
            double cpuScore = Math.min(1.0, cpuMOps / 1000.0) * Math.min(cores, 8) / 4.0;
            uploadFraction = Math.min(0.50f, uploadFraction * (float)(0.7 + cpuScore * 0.3));

            long chunkTimeNs = smallBw > 0
                    ? (long)(131_072_000.0 / smallBw)
                    : 2_000_000L;
            uploadBudgetNs = Math.max(1_000_000L, Math.min(4_000_000L, chunkTimeNs * 6));
            minUploadBudgetNs = Math.max(300_000L, chunkTimeNs);
        }

        // Round-trip latency floor
        if (result.smallBufferRoundTripNs > 0 && result.smallBufferSizeBytes > 0) {
            double scaledNs = result.smallBufferRoundTripNs * (128_000.0 / result.smallBufferSizeBytes);
            long roundTripFloor = (long)(scaledNs * 2.0);
            if (roundTripFloor > minUploadBudgetNs) {
                minUploadBudgetNs = roundTripFloor;
                if (announce) LOGGER.info("[Mercurizer] Round-trip floor: {} us", roundTripFloor / 1000);
            }
        }

        if (result.isLowConfidence) {
            MercurizerCapabilities caps = MercurizerCapabilities.getCached();
            if (caps != null) {
                uploadFraction *= gpuMultiplier(caps.renderer);
            } else {
                MercurizerVulkanDeviceInfo vkInfo = MercurizerVulkanProbe.probe();
                if (vkInfo != null) uploadFraction *= gpuMultiplier(vkInfo.deviceName);
            }
        }
        if (cpuMOps >= 900.0) {
            textureAnimThresholdNs = Long.MAX_VALUE;
        } else if (cpuMOps >= 450.0) {
            textureAnimThresholdNs = 22_000_000L;
        } else {
            textureAnimThresholdNs = 16_000_000L;
        }

        baseUploadFraction = uploadFraction;
        baseMinUploadBudgetNs = minUploadBudgetNs;
        MercurizerFrameTracker.configure(uploadBudgetNs, uploadFraction, minUploadBudgetNs, announce);
        if (announce) LOGGER.info("[Mercurizer] Tuning applied — fraction={}, budget={}us, minBudget={}us",
                String.format("%.2f", uploadFraction),
                uploadBudgetNs / 1000,
                minUploadBudgetNs / 1000);
    }

    public static void checkRefinement(File gameDirectory) {
        MercurizerBenchmarkResult lastResult = MercurizerTuning.lastResult;
        if (lastResult == null) return;
        if (!MercurizerConfig.isEnabled(MercurizerConfig.get().adaptiveRefinement)) return;
        if (MercurizerConfig.hasMeasurementOverrides()) return;
        // the test compares rounds with each other, the share must not move between them
        if (MercurizerRuntimePolicy.isTestRunning()) return;
        if (!MercurizerFrameTracker.isStable()) return;

        float uploadFraction = MercurizerFrameTracker.getUploadFraction();
        long uploadBudgetNs = MercurizerFrameTracker.getUploadBudgetNs();

        long now = System.nanoTime();
        if (MercurizerFrameTracker.stableStartNs < 0) {
            MercurizerFrameTracker.stableStartNs = now;
        }

        MercurizerFrameTracker.stableFractionSum += uploadFraction;
        MercurizerFrameTracker.stableBudgetSum += uploadBudgetNs;
        MercurizerFrameTracker.stableSamples++;

        if (now - MercurizerFrameTracker.stableStartNs < REFINEMENT_WINDOW_NS) return;
        if (MercurizerFrameTracker.stableSamples < REFINEMENT_SAMPLES) {
            MercurizerFrameTracker.resetRefinementWindow();
            return;
        }

        float refinedFraction = MercurizerFrameTracker.stableFractionSum / MercurizerFrameTracker.stableSamples;
        long refinedBudget = (long)(MercurizerFrameTracker.stableBudgetSum / MercurizerFrameTracker.stableSamples);
        MercurizerFrameTracker.resetRefinementWindow();

        // a lower share cost phones their flying gain in the comparison, so there it only goes up
        if (MercurizerMobile.isMobile()) refinedFraction = Math.max(refinedFraction, uploadFraction);

        if (refinedFraction < uploadFraction * 0.70f) {
            LOGGER.warn("[Mercurizer] Refinement skipped — fraction dropped too far (thermal throttle suspected)");
            MercurizerFrameTracker.resetRefinementWindow();
            return;
        }

        MercurizerBenchmarkResult refined = new MercurizerBenchmarkResult(
                lastResult.bufferUploadBandwidthMBps,
                lastResult.smallBufferUploadBandwidthMBps,
                lastResult.cpuThroughputMOpsPerSec,
                lastResult.availableProcessors,
                lastResult.rendererAtBenchmarkTime,
                lastResult.driverVersionAtBenchmarkTime,
                System.currentTimeMillis(),
                true,
                lastResult.smallBufferRoundTripNs,
                lastResult.benchmarkConfidenceScore,
                lastResult.isLowConfidence,
                lastResult.largeBufferSizeBytes,
                lastResult.smallBufferSizeBytes);

        MercurizerBenchmarkStore.updateLatestRefined(refined, gameDirectory);
        MercurizerTuning.lastResult = refined;
        LOGGER.info("[Mercurizer] Refined tuning saved — fraction={}, budget={}us",
                String.format("%.2f", refinedFraction), refinedBudget / 1000);
    }

    private static float gpuMultiplier(String renderer) {
        if (renderer == null) return 1.0f;
        String r = renderer.toLowerCase();
        if (r.contains("llvmpipe")) return 0.50f;
        if (r.contains("softpipe")) return 0.45f;
        if (r.contains("intel")) return 0.70f;
        return 1.0f;
    }
}
