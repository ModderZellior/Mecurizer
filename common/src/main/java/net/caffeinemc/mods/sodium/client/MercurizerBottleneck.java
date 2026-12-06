package net.caffeinemc.mods.sodium.client;

import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;

/**
 * Tells apart CPU and GPU bound play. The main signal is how long the GPU sits idle between frames, read from
 * timestamps the GPU writes at the start and end of every frame: a GPU that is the bottleneck starts the next
 * frame the moment it finishes the last one, a GPU that waits on the CPU has gaps. The time the buffer swap
 * blocks is kept as a second opinion, it works on NVIDIA but Intel drivers don't block there.
 */
public final class MercurizerBottleneck {
    public enum Kind { UNKNOWN, CPU, GPU, BALANCED, VSYNC, LIMIT }

    private static final int WINDOW = 120;
    private static final double GPU_IDLE = 0.10;
    private static final double CPU_IDLE = 0.35;
    private static final double GPU_SWAP_SHARE = 0.25;
    private static final double CPU_SWAP_SHARE = 0.08;
    // the Max Framerate slider's "unlimited" position
    private static final int UNLIMITED_FPS = 260;

    // results are read a few frames late so asking for them never stalls the pipeline
    private static final int SLOTS = 8;
    private static final int LAG = 4;

    // nobody needs this every frame, so outside tests it only looks for a moment twice a minute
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

    private static int[] startQueries, endQueries;
    private static boolean[] issued;
    private static long gpuFrame = 0;
    private static boolean timersFailed = false;
    // a driver that never finishes a timestamp doesn't really support them, whatever it reports
    private static final int MAX_UNANSWERED = 600;
    private static int unanswered = 0;
    private static long answered = 0;
    // the capabilities can show up between the start and the end of a frame, a lone end timestamp is no frame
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
        GL33.glQueryCounter(startQueries[slot], GL33.GL_TIMESTAMP);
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
        GL33.glQueryCounter(endQueries[slot], GL33.GL_TIMESTAMP);
        issued[slot] = true;
        gpuFrame++;
    }

    private static boolean timersReady() {
        if (timersFailed) return false;
        // translation layers on phones often lack timer queries; the swap time has to do there
        MercurizerCapabilities caps = MercurizerCapabilities.getCached();
        if (caps == null || !caps.hasTimerQuery) return false;
        if (startQueries == null) {
            try {
                startQueries = new int[SLOTS];
                endQueries = new int[SLOTS];
                issued = new boolean[SLOTS];
                GL15.glGenQueries(startQueries);
                GL15.glGenQueries(endQueries);
                // some translation layers list timer queries but reject timestamps, then every frame would add an error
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

    // idle time between the end of one old frame and the start of the next one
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
        int limit = mc.getFramerateLimitTracker().getFramerateLimit();
        int refresh = mc.getWindow().getRefreshRate();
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

    /**
     * @return share of time the GPU sat idle between frames, or -1 when timer queries aren't available
     */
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
