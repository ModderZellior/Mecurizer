package dev.edonme.mercurizer.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;
import java.util.Arrays;

public final class MercurizerBottleneck {
    public enum Kind { UNKNOWN, CPU, GPU, BALANCED, VSYNC, LIMIT, CAPPED }

    private static final int WINDOW = 120;
    private static final double GPU_IDLE = 0.10;
    private static final double CPU_IDLE = 0.35;
    private static final double GPU_SWAP_SHARE = 0.25;
    private static final double CPU_SWAP_SHARE = 0.08;
    private static final int UNLIMITED_FPS = 260;
    private static final int HIGHEST_FPS = 10_000;
    private static int unlimitedFps;
    private static final double STEADY_SPREAD = 0.03;

    private static final int SLOTS = 8;
    private static final int LAG = 4;

    private static final int MEASURE_FRAMES = WINDOW * 2;
    private static final long MEASURE_INTERVAL_NS = 30_000_000_000L;
    private static int measureFramesLeft = 0;
    private static long nextMeasure = 0;
    private static boolean measuring = false;

    private static final long[] frameNs = new long[WINDOW];
    private static final long[] swapNs = new long[WINDOW];
    private static int index = 0;
    private static int count = 0;
    private static long pendingSwapNs = 0;

    private static int[] startQueries, endQueries;
    private static boolean[] issued;
    private static long gpuFrame = 0;
    private static boolean timersFailed = false;
    private static final int MAX_UNANSWERED = 600;
    private static int unanswered = 0;
    private static long answered = 0;
    private static boolean startWritten = false;
    private static long idleSum = 0, spanSum = 0;
    private static int gpuSamples = 0;

    private static Kind kind = Kind.UNKNOWN;
    private static Kind candidate = Kind.UNKNOWN;
    private static double cappedFps = 0;
    private static double swapShare = 0;
    private static double gpuIdle = -1;

    private MercurizerBottleneck() {}

    public static void beginFrameGpu() {
        updateMeasuring();
        if (!measuring || !timersReady()) return;
        int slot = (int) (gpuFrame % SLOTS);
        GL33.glQueryCounter(startQueries[slot], GL33.GL_TIMESTAMP);
        startWritten = true;
        readOldFrame();
    }

    private static void updateMeasuring() {
        long now = System.nanoTime();
        if (measureFramesLeft > 0) {
            measureFramesLeft--;
        } else if (now >= nextMeasure) {
            measureFramesLeft = MEASURE_FRAMES;
            nextMeasure = now + MEASURE_INTERVAL_NS;
        }
        boolean next = measureFramesLeft > 0;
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
        GL33.glQueryCounter(endQueries[slot], GL33.GL_TIMESTAMP);
        issued[slot] = true;
        gpuFrame++;
    }

    private static boolean timersReady() {
        if (timersFailed) return false;
        MercurizerCapabilities caps = MercurizerCapabilities.getCached();
        if (caps == null || !caps.hasTimerQuery) return false;
        if (startQueries == null) {
            try {
                startQueries = new int[SLOTS];
                endQueries = new int[SLOTS];
                issued = new boolean[SLOTS];
                GL15.glGenQueries(startQueries);
                GL15.glGenQueries(endQueries);
                for (int i = 0; i < 16 && GL11.glGetError() != GL11.GL_NO_ERROR; i++) { }
                GL33.glQueryCounter(startQueries[0], GL33.GL_TIMESTAMP);
                if (GL11.glGetError() != GL11.GL_NO_ERROR) {
                    timersFailed = true;
                    return false;
                }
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
        if (GL15.glGetQueryObjecti(startQueries[b], GL15.GL_QUERY_RESULT_AVAILABLE) == 0) {
            if (answered == 0 && ++unanswered > MAX_UNANSWERED) timersFailed = true;
            return;
        }
        answered++;
        long startA = GL33.glGetQueryObjecti64(startQueries[a], GL15.GL_QUERY_RESULT);
        long endA = GL33.glGetQueryObjecti64(endQueries[a], GL15.GL_QUERY_RESULT);
        long startB = GL33.glGetQueryObjecti64(startQueries[b], GL15.GL_QUERY_RESULT);
        long span = startB - startA;
        long idle = Math.max(0, startB - endA);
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
        if (mc.level == null || mc.isPaused() || mc.getOverlay() != null) {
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

        double spread = spread();
        int limit = mc.getFramerateLimitTracker().getFramerateLimit();
        int refresh = mc.getWindow().getRefreshRate();
        Kind next;
        if (Boolean.TRUE.equals(mc.options.enableVsync().get()) && refresh > 0 && fps >= refresh * 0.93) {
            next = Kind.VSYNC;
        } else if (limit < unlimitedFps() && fps >= limit * 0.93) {
            next = Kind.LIMIT;
        } else if (spread < STEADY_SPREAD && (gpuIdle < 0 || gpuIdle > GPU_IDLE)) {
            next = Kind.CAPPED;
            cappedFps = fps;
        } else if (gpuIdle >= 0) {
            if (gpuIdle <= GPU_IDLE) next = Kind.GPU;
            else if (gpuIdle >= CPU_IDLE) next = Kind.CPU;
            else next = Kind.BALANCED;
        } else if (swapShare >= GPU_SWAP_SHARE) {
            next = Kind.GPU;
        } else if (swapShare <= CPU_SWAP_SHARE) {
            next = Kind.CPU;
        } else {
            next = Kind.BALANCED;
        }
        if (kind == Kind.UNKNOWN || next == candidate) kind = next;
        candidate = next;
        if (MercurizerTrial.isRunning()) return;
        MercurizerRenderScale.onWindow(kind, fps, gpuIdle);
        MercurizerCrowdLimit.onWindow(kind, fps);
    }

    private static double spread() {
        long[] sorted = new long[count];
        System.arraycopy(frameNs, 0, sorted, 0, count);
        Arrays.sort(sorted);
        long mid = sorted[count / 2];
        if (mid <= 0) return 1;
        return (double) (sorted[count * 9 / 10] - sorted[count / 10]) / mid;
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
            case CPU -> I18n.get("mercurizer.advice.cpu", mc.options.simulationDistance().get());
            case GPU -> I18n.get("mercurizer.advice.gpu", mc.options.renderDistance().get());
            case BALANCED -> I18n.get("mercurizer.advice.balanced", mc.options.renderDistance().get());
            default -> null;
        };
    }

    public static boolean isMeasured() {
        return kind != Kind.UNKNOWN;
    }

    public static String describe() {
        return switch (kind) {
            case CPU -> I18n.get("mercurizer.limit.cpu");
            case GPU -> I18n.get("mercurizer.limit.gpu");
            case BALANCED -> I18n.get("mercurizer.limit.balanced");
            case VSYNC -> I18n.get("mercurizer.limit.vsync");
            case LIMIT -> I18n.get("mercurizer.limit.limit");
            case CAPPED -> I18n.get("mercurizer.limit.capped", Math.round(cappedFps));
            default -> I18n.get("mercurizer.limit.unknown");
        };
    }

    static int unlimitedFps() {
        if (unlimitedFps == 0) {
            var values = Minecraft.getInstance().options.framerateLimit().values();
            int limit = UNLIMITED_FPS;
            while (limit < HIGHEST_FPS && values.validateValue(limit + 10).isPresent()) limit += 10;
            unlimitedFps = limit;
        }
        return unlimitedFps;
    }
}
