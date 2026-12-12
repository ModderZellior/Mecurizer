package net.caffeinemc.mods.sodium.client;

import com.mojang.blaze3d.platform.VideoMode;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.device.GpuDevice;
import net.minecraft.client.Minecraft;

import java.util.OptionalLong;

public final class MercurizerBottleneck {
    public enum Kind { UNKNOWN, CPU, GPU, BALANCED, VSYNC, LIMIT }

    private static final int WINDOW = 120;
    private static final double GPU_IDLE = 0.10;
    private static final double CPU_IDLE = 0.35;
    private static final double GPU_SWAP_SHARE = 0.25;
    private static final double CPU_SWAP_SHARE = 0.08;
    private static final int UNLIMITED_FPS = 260;

    private static final int SLOTS = 8;
    private static final int LAG = 4;

    private static final int MEASURE_FRAMES = WINDOW * 2;
    private static final long MEASURE_INTERVAL_NS = 30_000_000_000L;
    private static int measureFramesLeft = 0;
    private static long nextMeasure = 0;
    private static boolean measuring = false;
    private static volatile boolean alwaysMeasure = false;

    private static final long[] frameNs = new long[WINDOW];
    private static final long[] swapNs = new long[WINDOW];
    private static int index = 0;
    private static int count = 0;
    private static long pendingSwapNs = 0;

    private static GpuQueryPool queries;
    private static double timestampPeriod = 1;
    private static boolean[] issued;
    private static long gpuFrame = 0;
    private static boolean timersFailed = false;
    private static boolean startWritten = false;
    private static long idleSum = 0, spanSum = 0;
    private static int gpuSamples = 0;

    private static Kind kind = Kind.UNKNOWN;
    private static double swapShare = 0;
    private static double gpuIdle = -1;

    private MercurizerBottleneck() {}

    public static void beginFrameGpu() {
        updateMeasuring();
        if (!measuring || !timersReady()) return;
        int slot = (int) (gpuFrame % SLOTS);
        RenderSystem.getDevice().createCommandEncoder().writeTimestamp(queries, slot);
        startWritten = true;
        readOldFrame();
    }

    private static void updateMeasuring() {
        boolean always = alwaysMeasure || MercurizerTestRecorder.isRecording();
        long now = System.nanoTime();
        if (measureFramesLeft > 0) {
            measureFramesLeft--;
        } else if (now >= nextMeasure) {
            measureFramesLeft = MEASURE_FRAMES;
            nextMeasure = now + MEASURE_INTERVAL_NS;
        }
        boolean next = always || measureFramesLeft > 0;
        if (next && !measuring) {
            index = 0;
            count = 0;
            pendingSwapNs = 0;
            idleSum = 0;
            spanSum = 0;
            gpuSamples = 0;
        }
        measuring = next;
    }

    public static void endFrameGpu() {
        if (!measuring || !timersReady()) return;
        if (!startWritten) return;
        startWritten = false;
        int slot = (int) (gpuFrame % SLOTS);
        RenderSystem.getDevice().createCommandEncoder().writeTimestamp(queries, SLOTS + slot);
        issued[slot] = true;
        gpuFrame++;
    }

    private static boolean timersReady() {
        if (timersFailed) return false;
        MercurizerCapabilities caps = MercurizerCapabilities.getCached();
        if (caps != null && !caps.hasTimerQuery) return false;
        if (queries == null) {
            try {
                GpuDevice device = RenderSystem.getDevice();
                queries = device.createTimestampQueryPool(SLOTS * 2);
                timestampPeriod = device.getDeviceInfo().timestampPeriod();
                issued = new boolean[SLOTS];
            } catch (RuntimeException e) {
                timersFailed = true;
                return false;
            }
        }
        return true;
    }

    private static void readOldFrame() {
        if (gpuFrame < LAG + 1) return;
        int a = (int) ((gpuFrame - LAG - 1) % SLOTS);
        int b = (int) ((gpuFrame - LAG) % SLOTS);
        if (!issued[a] || !issued[b]) return;
        OptionalLong startA = queries.getValue(a);
        OptionalLong endA = queries.getValue(SLOTS + a);
        OptionalLong startB = queries.getValue(b);
        if (startA.isEmpty() || endA.isEmpty() || startB.isEmpty()) return;
        long span = Math.round((startB.getAsLong() - startA.getAsLong()) * timestampPeriod);
        long idle = Math.max(0, Math.round((startB.getAsLong() - endA.getAsLong()) * timestampPeriod));
        if (span <= 0 || span > 1_000_000_000L) return;
        idleSum += Math.min(idle, span);
        spanSum += span;
        gpuSamples++;
    }

    public static void recordSwap(long ns) {
        if (measuring) pendingSwapNs += ns;
    }

    public static void onFrameFinished(long ns) {
        if (!measuring) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused() || mc.gui.overlay() != null) {
            pendingSwapNs = 0;
            idleSum = 0;
            spanSum = 0;
            gpuSamples = 0;
            return;
        }
        frameNs[index] = ns;
        swapNs[index] = Math.min(pendingSwapNs, ns);
        pendingSwapNs = 0;
        index = (index + 1) % WINDOW;
        if (count < WINDOW) count++;
        if (index == 0) classify(mc);
    }

    private static void classify(Minecraft mc) {
        long frames = 0, swaps = 0;
        for (int i = 0; i < count; i++) {
            frames += frameNs[i];
            swaps += swapNs[i];
        }
        if (frames <= 0) return;
        swapShare = (double) swaps / frames;
        gpuIdle = gpuSamples >= WINDOW / 2 && spanSum > 0 ? (double) idleSum / spanSum : -1;
        idleSum = 0;
        spanSum = 0;
        gpuSamples = 0;

        double fps = count / (frames / 1_000_000_000.0);
        int limit = mc.getFramerateLimitTracker().getFramerateLimit();
        VideoMode mode = mc.getWindow().getActiveVideoMode();
        int refresh = mode != null ? Math.round(mode.getRefreshRate()) : 0;
        if (Boolean.TRUE.equals(mc.options.enableVsync().get()) && refresh > 0 && fps >= refresh * 0.93) {
            kind = Kind.VSYNC;
        } else if (limit < UNLIMITED_FPS && fps >= limit * 0.93) {
            kind = Kind.LIMIT;
        } else if (gpuIdle >= 0) {
            if (gpuIdle <= GPU_IDLE) kind = Kind.GPU;
            else if (gpuIdle >= CPU_IDLE) kind = Kind.CPU;
            else kind = Kind.BALANCED;
        } else if (swapShare >= GPU_SWAP_SHARE) {
            kind = Kind.GPU;
        } else if (swapShare <= CPU_SWAP_SHARE) {
            kind = Kind.CPU;
        } else {
            kind = Kind.BALANCED;
        }
    }

    public static void setAlwaysMeasure(boolean always) {
        alwaysMeasure = always;
    }

    public static Kind getKind() {
        return kind;
    }

    public static double getSwapShare() {
        return swapShare;
    }

    public static double getGpuIdle() {
        return gpuIdle;
    }

    public static String advice() {
        Minecraft mc = Minecraft.getInstance();
        return switch (kind) {
            case CPU -> String.format("Tip: lower simulation distance (%d), lighter graphics won't help", mc.options.simulationDistance().get());
            case GPU -> String.format("Tip: lower render distance (%d) or turn off improved transparency", mc.options.renderDistance().get());
            case BALANCED -> String.format("Tip: lower render distance (%d) first", mc.options.renderDistance().get());
            default -> null;
        };
    }

    public static String describe() {
        return switch (kind) {
            case CPU -> "CPU (graphics card is waiting)";
            case GPU -> "graphics card";
            case BALANCED -> "CPU and graphics card about equally";
            case VSYNC -> "VSync (monitor refresh rate)";
            case LIMIT -> "frame rate limit (Max Framerate or AFK)";
            default -> "not measured yet";
        };
    }
}
