package net.caffeinemc.mods.sodium.client;

import net.caffeinemc.mods.sodium.client.compatibility.workarounds.Workarounds;
import net.caffeinemc.mods.sodium.client.compatibility.workarounds.intel.IntelWorkarounds;

public final class MercurizerRuntimePolicy {
    private static final boolean DETECTED_SAFE_STAGING_PATH = computeSafeStagingPath();
    private static final boolean SAFE_STAGING_PATH = MercurizerConfig.get().safeStagingPath != null
            ? MercurizerConfig.get().safeStagingPath
            : DETECTED_SAFE_STAGING_PATH;

    private static volatile int defaultChunkWorkerCount = -1;
    // set by the comparison test: every hook then gives Sodium its own values, as if Mercurizer weren't installed
    private static volatile boolean stockSodium = false;
    // set by the full test to hand single features back to Sodium, or hold them still, one at a time
    public static final int SODIUM_UPLOAD_SHARE = 1, SODIUM_MIN_BUDGET = 2, HELD_UPLOAD = 4, SODIUM_CHUNK_THREADS = 8,
            SODIUM_TEXTURES = 16, SODIUM_SORTING = 32, SAFE_PATH_OFF = 64;
    private static volatile int testChanges = 0;
    private static volatile boolean testRunning = false;
    private static volatile int sodiumChunkWorkerCount = -1;

    private MercurizerRuntimePolicy() {
    }

    private static boolean computeSafeStagingPath() {
        if (IntelWorkarounds.isUsingIntelGen8OrOlder()) {
            return true;
        }
        return false;
    }

    public static boolean preferSafeStagingPath() {
        return safePath();
    }

    public static boolean isStockSodium() {
        return stockSodium;
    }

    public static void setStockSodium(boolean stock) {
        stockSodium = stock;
    }

    // the Sodium rounds and the test round without it run the normal path even where the safe one was picked
    private static boolean safePath() {
        return SAFE_STAGING_PATH && !stockSodium && (testChanges & SAFE_PATH_OFF) == 0;
    }

    public static boolean usesSodium(int feature) {
        return stockSodium || (testChanges & feature) != 0;
    }

    public static boolean hasTestChange(int change) {
        return (testChanges & change) != 0;
    }

    public static void setTestChanges(int changes) {
        testChanges = changes;
    }

    public static boolean isTestRunning() {
        return testRunning;
    }

    public static void setTestRunning(boolean running) {
        testRunning = running;
    }

    /**
     * @return the thread count Sodium picked on its own the last time the renderer was built, or -1 before that
     */
    public static int getSodiumChunkWorkerCount() {
        return sodiumChunkWorkerCount;
    }

    public static boolean isSafeStagingPathDetected() {
        return DETECTED_SAFE_STAGING_PATH;
    }

    public static int getEffectiveCpuRenderAheadLimit(int configuredLimit) {
        if (safePath()) {
            return Math.min(configuredLimit, 1);
        }
        return configuredLimit;
    }

    public static int getEffectiveChunkWorkerCount(int sodiumDefault) {
        sodiumChunkWorkerCount = sodiumDefault;
        if (usesSodium(SODIUM_CHUNK_THREADS)) return sodiumDefault;
        int cores = Runtime.getRuntime().availableProcessors();
        defaultChunkWorkerCount = safePath() ? 1 : Math.min(sodiumDefault, Math.max(1, cores / 2));
        if (MercurizerMobile.isMobile()) {
            defaultChunkWorkerCount = Math.min(defaultChunkWorkerCount, MercurizerMobile.chunkWorkerLimit(cores));
        }
        Integer configured = MercurizerConfig.get().chunkBuilderThreads;
        if (configured != null) {
            return Math.max(1, Math.min(cores, configured));
        }
        return defaultChunkWorkerCount;
    }

    public static int getDefaultChunkWorkerCount() {
        if (defaultChunkWorkerCount > 0) return defaultChunkWorkerCount;
        if (MercurizerMobile.isMobile()) return MercurizerMobile.chunkWorkerLimit(Runtime.getRuntime().availableProcessors());
        return safePath() ? 1 : Math.max(1, Runtime.getRuntime().availableProcessors() / 2);
    }

    public static boolean shouldAnimateVisibleTexturesThisFrame(long frameTimeNanos) {
        if (usesSodium(SODIUM_TEXTURES)) return true;
        if (safePath() && MercurizerConfig.get().textureAnimThresholdMs == null) {
            return frameTimeNanos < 33_000_000L;
        }
        return frameTimeNanos < MercurizerTuning.getTextureAnimThresholdNs();
    }
}
