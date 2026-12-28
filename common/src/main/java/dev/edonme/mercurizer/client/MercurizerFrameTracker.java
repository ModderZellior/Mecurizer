package dev.edonme.mercurizer.client;

public final class MercurizerFrameTracker {
    private static final int WINDOW = 16;

    private static final long[] frames = new long[WINDOW];
    private static int index = 0;
    private static int count = 0;
    private static final double TYPICAL_FOLLOW_NS = 5_000_000_000.0;
    private static long typicalFrameNs = -1;

    private static float currentFraction = -1;
    private static long currentBudget = -1;
    private static volatile long recoveryUntilNs = 0;

    private MercurizerFrameTracker() {}

    public static void record(long frameNs) {
        if (frameNs <= 0) return;
        frames[index] = frameNs;
        index = (index + 1) % WINDOW;
        if (count < WINDOW) count++;

        if (typicalFrameNs < 0) {
            typicalFrameNs = frameNs;
        } else {
            long sample = Math.min(frameNs, typicalFrameNs * 2);
            typicalFrameNs += (long) ((sample - typicalFrameNs) * Math.min(1.0, frameNs / TYPICAL_FOLLOW_NS));
        }

        if (count == WINDOW && frameNs > smoothed() * 2) {
            recoveryUntilNs = System.nanoTime() + 2_000_000_000L;
        }
    }

    private static long smoothed() {
        if (count == 0) return target();
        long sum = 0;
        for (int i = 0; i < count; i++) sum += frames[i];
        return sum / count;
    }

    public static double getRecentMeanFrameTimeNs() {
        return smoothed();
    }

    private static long target() {
        return typicalFrameNs < 0 ? 16_666_667L : typicalFrameNs;
    }

    public static float getDynamicUploadFraction(float base) {
        if (currentFraction < 0) currentFraction = base;
        long avg = smoothed();
        long tgt = target();
        float ideal;
        if (avg <= tgt) {
            ideal = base;
        } else {
            double pressure = (double) avg / tgt;
            ideal = (float) (base * Math.max(0.3, 1.0 - (pressure - 1.0) * 0.5));
        }
        if (ideal < currentFraction) {
            currentFraction += (ideal - currentFraction) * 0.3f;
        } else {
            currentFraction += (ideal - currentFraction) * 0.02f;
        }
        return currentFraction;
    }

    public static void resetDynamicValues() {
        currentFraction = -1;
        currentBudget = -1;
    }

    public static boolean isRecovering() {
        return System.nanoTime() < recoveryUntilNs;
    }

    public static long getDynamicMinBudgetNs(long base) {
        if (currentBudget < 0) currentBudget = base;
        long avg = smoothed();
        long tgt = target();
        long ideal;
        if (avg <= tgt) {
            ideal = base;
        } else {
            double pressure = (double) avg / tgt;
            ideal = (long) (base * Math.max(0.25, 1.0 - (pressure - 1.0) * 0.6));
        }
        if (ideal < currentBudget) {
            currentBudget += (long) ((ideal - currentBudget) * 0.3);
        } else {
            currentBudget += (long) ((ideal - currentBudget) * 0.02);
        }
        return currentBudget;
    }
}
