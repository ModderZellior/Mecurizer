package dev.edonme.mercurizer.client;

import net.caffeinemc.mods.sodium.client.render.chunk.translucent_sorting.SortBehavior;

public final class MercurizerRuntimePolicy {
    private static final boolean SAFE_STAGING_PATH = Boolean.TRUE.equals(MercurizerConfig.get().safeStagingPath);

    private static volatile int defaultChunkWorkerCount = -1;
    private static volatile int sodiumChunkWorkerCount = -1;

    private static final double SLOW_FRAME = 1.5;

    private MercurizerRuntimePolicy() {
    }

    public static boolean preferSafeStagingPath() {
        return SAFE_STAGING_PATH;
    }

    public static SortBehavior getSortBehavior(SortBehavior configured) {
        return configured == SortBehavior.OFF || MercurizerComparison.isSodiumOnly() ? configured : SortBehavior.DYNAMIC_DEFER_NEARBY_ONE_FRAME;
    }

    public static int getSodiumChunkWorkerCount() {
        return sodiumChunkWorkerCount;
    }

    public static int getEffectiveCpuRenderAheadLimit(int configuredLimit) {
        if (preferSafeStagingPath()) {
            return Math.min(configuredLimit, 1);
        }
        return configuredLimit;
    }

    public static int getEffectiveChunkWorkerCount(int sodiumDefault) {
        sodiumChunkWorkerCount = sodiumDefault;
        int cores = Runtime.getRuntime().availableProcessors();
        defaultChunkWorkerCount = preferSafeStagingPath() ? 1 : Math.min(sodiumDefault, Math.max(1, cores / 2));
        if (MercurizerMobile.isMobile()) {
            defaultChunkWorkerCount = Math.min(defaultChunkWorkerCount, MercurizerMobile.chunkWorkerLimit(cores));
        }
        if (MercurizerComparison.isSodiumOnly()) return sodiumDefault;
        Integer configured = MercurizerConfig.get().chunkBuilderThreads;
        if (configured != null) {
            return Math.max(1, Math.min(cores, configured));
        }
        return defaultChunkWorkerCount;
    }

    public static int getDefaultChunkWorkerCount() {
        if (defaultChunkWorkerCount > 0) return defaultChunkWorkerCount;
        if (MercurizerMobile.isMobile()) return MercurizerMobile.chunkWorkerLimit(Runtime.getRuntime().availableProcessors());
        return preferSafeStagingPath() ? 1 : Math.max(1, Runtime.getRuntime().availableProcessors() / 2);
    }

    public static boolean shouldAnimateVisibleTexturesThisFrame(long frameTimeNanos) {
        if (MercurizerComparison.isSodiumOnly()) return true;
        long limit = MercurizerTuning.getTextureAnimThresholdNs();
        if (MercurizerConfig.get().textureAnimThresholdMs == null) {
            if (preferSafeStagingPath()) limit = 33_000_000L;
            limit = Math.max(limit, (long) (MercurizerFrameTracker.getRecentMeanFrameTimeNs() * SLOW_FRAME));
        }
        return frameTimeNanos < limit;
    }
}
