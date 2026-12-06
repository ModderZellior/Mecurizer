package net.caffeinemc.mods.sodium.client;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.util.Arrays;

public final class MercurizerBenchmark {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mercurizer");

    private static final int LARGE_SIZE = 4 * 1024 * 1024;
    private static final int SMALL_SIZE = 1024 * 1024;
    private static final int LARGE_WARMUP = 12;
    private static final int LARGE_RUNS = 30;
    private static final int SMALL_WARMUP = 12;
    private static final int SMALL_RUNS = 30;
    private static final int LATENCY_RUNS = 20;
    private static final double TRIM = 0.15;
    private static final double SPIKE_FACTOR = 3.0;
    private static final double COV_LOW_CONFIDENCE = 0.20;
    private static final int UPLOADS_PER_BATCH = 4;

    public static MercurizerBenchmarkResult run(MercurizerCapabilities caps) {
        if (caps == null) return runCpuOnly();
        return runFull(caps);
    }

    private static MercurizerBenchmarkResult runCpuOnly() {
        LOGGER.info("[Mercurizer] Vulkan backend — running GPU probe and CPU benchmark");
        double[] cpuResult = runCpuBenchmark();
        double cpuScore = cpuResult[0];
        double cpuCov  = cpuResult[1];
        int cores = Runtime.getRuntime().availableProcessors();
        boolean lowConf = cpuCov > COV_LOW_CONFIDENCE;
        LOGGER.info("[Mercurizer]   CPU score: {} x {} threads (CoV {}){}",
                String.format("%.0f", cpuScore), cores,
                String.format("%.0f%%", cpuCov * 100),
                lowConf ? " [LOW CONFIDENCE]" : "");
        MercurizerBenchmarkResult result = new MercurizerBenchmarkResult(
                -1, -1, cpuScore, cores,
                "Vulkan", "Vulkan",
                System.currentTimeMillis(), false,
                0, cpuCov, lowConf, 0, 0);
        addProbes(result);
        return result;
    }

    private static MercurizerBenchmarkResult runFull(MercurizerCapabilities caps) {
        LOGGER.info("[Mercurizer] Starting GPU + CPU benchmark...");
        int savedBinding = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        ByteBuffer largeBuf = MemoryUtil.memAlloc(LARGE_SIZE);
        ByteBuffer smallBuf = MemoryUtil.memAlloc(SMALL_SIZE);
        fillBuffer(largeBuf); fillBuffer(smallBuf);
        int largeVbo = GL15.glGenBuffers();
        int smallVbo = GL15.glGenBuffers();

        double largeBw, smallBw, largeCov, smallCov, roundTripNs;
        try {
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, largeVbo);
            for (int i = 0; i < LARGE_WARMUP; i++) { largeBuf.rewind(); GL15.glBufferData(GL15.GL_ARRAY_BUFFER, largeBuf, GL15.GL_STREAM_DRAW); }
            GL11.glFinish();
            long[] largeSamples = new long[LARGE_RUNS];
            for (int i = 0; i < LARGE_RUNS; i++) {
                largeSamples[i] = uploadBatch(largeBuf);
            }
            largeBw  = bandwidthFromSamples(largeSamples, LARGE_SIZE);
            largeCov = coefficientOfVariation(largeSamples);

            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, smallVbo);
            for (int i = 0; i < SMALL_WARMUP; i++) { smallBuf.rewind(); GL15.glBufferData(GL15.GL_ARRAY_BUFFER, smallBuf, GL15.GL_STREAM_DRAW); }
            GL11.glFinish();
            long[] smallSamples = new long[SMALL_RUNS];
            for (int i = 0; i < SMALL_RUNS; i++) {
                smallSamples[i] = uploadBatch(smallBuf);
            }
            smallBw  = bandwidthFromSamples(smallSamples, SMALL_SIZE);
            smallCov = coefficientOfVariation(smallSamples);

            long[] latencySamples = new long[LATENCY_RUNS];
            for (int i = 0; i < LATENCY_RUNS; i++) {
                smallBuf.rewind();
                long t = System.nanoTime();
                GL15.glBufferData(GL15.GL_ARRAY_BUFFER, smallBuf, GL15.GL_STREAM_DRAW);
                GL11.glFinish();
                latencySamples[i] = System.nanoTime() - t;
            }
            roundTripNs = trimmedMean(removeSpikesByMedian(latencySamples));
        } finally {
            MemoryUtil.memFree(largeBuf); MemoryUtil.memFree(smallBuf);
            GL15.glDeleteBuffers(largeVbo); GL15.glDeleteBuffers(smallVbo);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, savedBinding);
        }

        double[] cpuResult = runCpuBenchmark();
        double cpuScore = cpuResult[0];
        double cpuCov  = cpuResult[1];
        int cores = Runtime.getRuntime().availableProcessors();
        double worstCov = Math.max(largeCov, Math.max(smallCov, cpuCov));
        boolean lowConf = worstCov > COV_LOW_CONFIDENCE;
        LOGGER.info("[Mercurizer] Benchmark complete — GPU: {}/{} MB/s  CPU score: {} x {}  RT: {} us  CoV: {}{}",
                String.format("%.0f", largeBw), String.format("%.0f", smallBw),
                String.format("%.0f", cpuScore), cores,
                String.format("%.0f", roundTripNs / 1000.0),
                String.format("%.0f%%", worstCov * 100),
                lowConf ? " [LOW CONFIDENCE]" : "");
        MercurizerBenchmarkResult result = new MercurizerBenchmarkResult(
                largeBw, smallBw, cpuScore, cores,
                caps.renderer, caps.version,
                System.currentTimeMillis(), false,
                roundTripNs, worstCov, lowConf,
                LARGE_SIZE, SMALL_SIZE);
        addProbes(result);
        return result;
    }

    static void addProbes(MercurizerBenchmarkResult result) {
        Window window = Minecraft.getInstance().getWindow();
        int width = Math.max(640, window.getWidth());
        int height = Math.max(360, window.getHeight());
        MercurizerGpuProbe.Result gpu = MercurizerGpuProbe.run(width, height);
        // the size also marks that the probe ran, so a card it can't measure isn't asked again every start
        result.benchmarkWidth = width;
        result.benchmarkHeight = height;
        if (gpu.supported) {
            result.fillMPixelsPerMs = gpu.fillMPixelsPerMs;
            result.trianglesPerMs = gpu.trianglesPerMs;
            result.mergeShaderNsPerMpx = gpu.mergeShaderNsPerMpx;
        }
        if (result.cpuSingleSectionsPerMs <= 0) {
            MercurizerCpuProbe.Result cpu = lastCpuProbe != null ? lastCpuProbe : MercurizerCpuProbe.run();
            setCpuProbe(result, cpu);
        }
        result.maxHeapMb = (int) (Runtime.getRuntime().maxMemory() / (1024 * 1024));

        LOGGER.info("[Mercurizer]   Fill rate: {} Mpx/ms, triangles: {}/ms (CoV {}), merged faces {} ns per Mpx more, at {}x{}",
                String.format("%.1f", gpu.fillMPixelsPerMs), String.format("%.0f", gpu.trianglesPerMs),
                String.format("%.0f%%", gpu.cov * 100), String.format("%.0f", gpu.mergeShaderNsPerMpx), width, height);
        LOGGER.info("[Mercurizer]   Chunk building: {} sections/ms on 1 thread, {} on {} threads ({}x), heap {} MB",
                String.format("%.2f", result.cpuSingleSectionsPerMs), String.format("%.2f", result.cpuMultiSectionsPerMs), result.availableProcessors,
                String.format("%.1f", result.cpuSingleSectionsPerMs > 0 ? result.cpuMultiSectionsPerMs / result.cpuSingleSectionsPerMs : 0),
                result.maxHeapMb);
    }

    // several uploads behind one fence, like a frame's worth of chunk uploads, instead of a full stall after each
    private static long uploadBatch(ByteBuffer buf) {
        long start = System.nanoTime();
        for (int i = 0; i < UPLOADS_PER_BATCH; i++) {
            buf.rewind();
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, buf, GL15.GL_STREAM_DRAW);
        }
        long fence = GL32C.glFenceSync(GL32C.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        // some translation layers on phones hand out no fences; a time limit keeps a broken one from hanging the game
        if (fence != 0) {
            GL32C.glClientWaitSync(fence, GL32C.GL_SYNC_FLUSH_COMMANDS_BIT, 1_000_000_000L);
            GL32C.glDeleteSync(fence);
        } else {
            GL11.glFinish();
        }
        return (System.nanoTime() - start) / UPLOADS_PER_BATCH;
    }

    private static MercurizerCpuProbe.Result lastCpuProbe;

    // the chunk building probe replaced the old arithmetic loop, which swung by almost 30% between runs on the same laptop
    private static double[] runCpuBenchmark() {
        MercurizerCpuProbe.Result probe = MercurizerCpuProbe.run();
        lastCpuProbe = probe;
        return new double[]{ MercurizerCpuProbe.score(probe), probe.cov };
    }

    static void setCpuProbe(MercurizerBenchmarkResult result, MercurizerCpuProbe.Result cpu) {
        result.cpuSingleSectionsPerMs = cpu.singleSectionsPerMs;
        result.cpuMultiSectionsPerMs = cpu.multiSectionsPerMs;
    }

    private static double bandwidthFromSamples(long[] samples, int bufferSize) {
        double meanNs = trimmedMean(removeSpikesByMedian(samples));
        return meanNs > 0 ? (bufferSize * 1e9) / (meanNs * 1024.0 * 1024.0) : 1.0;
    }

    static long[] removeSpikesByMedian(long[] samples) {
        long[] sorted = Arrays.copyOf(samples, samples.length);
        Arrays.sort(sorted);
        long median = sorted[sorted.length / 2];
        long threshold = (long) (median * SPIKE_FACTOR);
        int valid = 0;
        for (long s : samples) if (s > 0 && s <= threshold) valid++;
        if (valid == 0) return samples;
        long[] out = new long[valid]; int idx = 0;
        for (long s : samples) if (s > 0 && s <= threshold) out[idx++] = s;
        return out;
    }

    static double trimmedMean(long[] samples) {
        long[] sorted = Arrays.copyOf(samples, samples.length);
        Arrays.sort(sorted);
        int lo = (int) Math.floor(sorted.length * TRIM);
        int hi = sorted.length - lo;
        if (hi <= lo) return sorted[sorted.length / 2];
        double sum = 0;
        for (int i = lo; i < hi; i++) sum += sorted[i];
        return sum / (hi - lo);
    }

    static double coefficientOfVariation(long[] raw) {
        long[] clean  = removeSpikesByMedian(raw);
        long[] sorted = Arrays.copyOf(clean, clean.length);
        Arrays.sort(sorted);
        int lo = (int) Math.floor(sorted.length * TRIM);
        int hi = sorted.length - lo;
        if (hi <= lo) return 0;
        double sum = 0;
        for (int i = lo; i < hi; i++) sum += sorted[i];
        double mean = sum / (hi - lo);
        if (mean <= 0) return 0;
        double varSum = 0;
        for (int i = lo; i < hi; i++) varSum += Math.pow(sorted[i] - mean, 2);
        return Math.sqrt(varSum / (hi - lo)) / mean;
    }

    private static void fillBuffer(ByteBuffer buf) {
        for (int i = 0; i < buf.capacity(); i++) buf.put((byte) (i & 0xFF));
        buf.flip();
    }
}
