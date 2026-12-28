package dev.edonme.mercurizer.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

public final class MercurizerBenchmarkStore {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mercurizer");
    private static final String DIR = "mercurizer";
    private static volatile String activeFile = "benchmark.json";

    public static void setActiveRenderer(boolean isVulkan) {
        activeFile = isVulkan ? "vulkan-benchmark.json" : "opengl-benchmark.json";
    }
    private static final int MAX_HISTORY = 3;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final double[] WEIGHTS = { 0.5, 0.3, 0.2 };

    private static class HistoryWrapper {
        List<MercurizerBenchmarkResult> history = new ArrayList<>();
        int gameStartCount = 0;
    }

    public static void useDevice(String device, File gameDirectory) {
        MercurizerBenchmarkResult latest = loadLatest(gameDirectory);
        if (device == null || latest != null && device.equals(latest.rendererAtBenchmarkTime)) return;
        Path dir = new File(gameDirectory, DIR).toPath();
        Path active = dir.resolve(activeFile);
        Path stored = dir.resolve(deviceFile(device));
        try {
            if (latest != null) {
                Files.move(active, dir.resolve(deviceFile(latest.rendererAtBenchmarkTime)), StandardCopyOption.REPLACE_EXISTING);
            }
            if (Files.exists(stored)) {
                Files.move(stored, active, StandardCopyOption.REPLACE_EXISTING);
            }
            if (latest != null) LOGGER.info("[Mercurizer] GPU changed from {} to {}", latest.rendererAtBenchmarkTime, device);
        } catch (IOException e) {
            LOGGER.warn("[Mercurizer] Could not switch the stored benchmark to {}: {}", device, e.getMessage());
        }
    }

    private static String deviceFile(String device) {
        return activeFile.replace(".json", "-" + String.valueOf(device).replaceAll("[^A-Za-z0-9]+", "-") + ".json");
    }

    public static boolean needsBenchmark(MercurizerCapabilities caps, File gameDirectory) {
        MercurizerBenchmarkResult latest = loadLatest(gameDirectory);
        if (latest == null) return true;
        if (latest.cpuThroughputMOpsPerSec <= 0) return true;
        if (latest.cpuSingleSectionsPerMs <= 0) return true;
        if (latest.trianglesPerMs > 0 && latest.mergeShaderNsPerMpx == 0) return true;
        return !caps.renderer.equals(latest.rendererAtBenchmarkTime) ||
               !caps.version.equals(latest.driverVersionAtBenchmarkTime);
    }

    public static void saveWithHistory(MercurizerBenchmarkResult result, File gameDirectory) {
        HistoryWrapper w = loadWrapper(gameDirectory);
        if (result.cpuSingleSectionsPerMs > 0) {
            w.history.removeIf(old -> old.cpuSingleSectionsPerMs <= 0);
        }
        w.history.add(0, result);
        if (w.history.size() > MAX_HISTORY) w.history = new ArrayList<>(w.history.subList(0, MAX_HISTORY));
        writeWrapper(w, gameDirectory);
    }

    public static MercurizerBenchmarkResult load(File gameDirectory) {
        List<MercurizerBenchmarkResult> history = loadHistory(gameDirectory);
        if (history.isEmpty()) return null;
        return computeWeightedAverage(history);
    }

    public static MercurizerBenchmarkResult loadLatest(File gameDirectory) {
        List<MercurizerBenchmarkResult> history = loadHistory(gameDirectory);
        return history.isEmpty() ? null : history.get(0);
    }

    public static List<MercurizerBenchmarkResult> loadHistory(File gameDirectory) {
        return new ArrayList<>(loadWrapper(gameDirectory).history);
    }

    public static int loadGameStartCount(File gameDirectory) {
        return loadWrapper(gameDirectory).gameStartCount;
    }

    public static void incrementGameStartCount(File gameDirectory) {
        HistoryWrapper w = loadWrapper(gameDirectory);
        w.gameStartCount++;
        writeWrapper(w, gameDirectory);
    }

    public static void resetStartupSequence(File gameDirectory) {
        writeWrapper(new HistoryWrapper(), gameDirectory);
    }

    private static HistoryWrapper loadWrapper(File gameDirectory) {
        File file = new File(new File(gameDirectory, DIR), activeFile);
        if (!file.exists()) return new HistoryWrapper();
        try (Reader reader = new FileReader(file)) {
            HistoryWrapper w = GSON.fromJson(reader, HistoryWrapper.class);
            if (w == null) return new HistoryWrapper();
            if (w.history == null) w.history = new ArrayList<>();
            return w;
        } catch (Exception e) {
            LOGGER.warn("[Mercurizer] Could not read benchmark.json, will re-run benchmark: {}", e.getMessage());
            return new HistoryWrapper();
        }
    }

    private static void writeWrapper(HistoryWrapper wrapper, File gameDirectory) {
        File dir = new File(gameDirectory, DIR);
        if (!dir.exists() && !dir.mkdirs()) {
            LOGGER.warn("[Mercurizer] Could not create directory: {}", dir);
            return;
        }
        try (Writer writer = new FileWriter(new File(dir, activeFile))) {
            GSON.toJson(wrapper, writer);
        } catch (IOException e) {
            LOGGER.warn("[Mercurizer] Could not save benchmark results: {}", e.getMessage());
        }
    }

    private static MercurizerBenchmarkResult computeWeightedAverage(List<MercurizerBenchmarkResult> history) {
        int n = Math.min(history.size(), MAX_HISTORY);
        double weightSum = 0;
        for (int i = 0; i < n; i++) weightSum += WEIGHTS[i];

        double largeBw = 0, smallBw = 0, cpuScore = 0, roundTripNs = 0;
        double largeBwWeightSum = 0, smallBwWeightSum = 0, roundTripWeightSum = 0;

        for (int i = 0; i < n; i++) {
            double w = WEIGHTS[i] / weightSum;
            MercurizerBenchmarkResult r = history.get(i);
            cpuScore += r.cpuThroughputMOpsPerSec * w;
            if (r.bufferUploadBandwidthMBps > 0) {
                largeBw += r.bufferUploadBandwidthMBps * WEIGHTS[i];
                largeBwWeightSum += WEIGHTS[i];
            }
            if (r.smallBufferUploadBandwidthMBps > 0) {
                smallBw += r.smallBufferUploadBandwidthMBps * WEIGHTS[i];
                smallBwWeightSum += WEIGHTS[i];
            }
            if (r.smallBufferRoundTripNs > 0) {
                roundTripNs += r.smallBufferRoundTripNs * WEIGHTS[i];
                roundTripWeightSum += WEIGHTS[i];
            }
        }

        double finalLargeBw = largeBwWeightSum > 0 ? largeBw / largeBwWeightSum : -1;
        double finalSmallBw = smallBwWeightSum > 0 ? smallBw / smallBwWeightSum : -1;
        double finalRoundTrip = roundTripWeightSum > 0 ? roundTripNs / roundTripWeightSum : 0;

        MercurizerBenchmarkResult latest = history.get(0);
        MercurizerBenchmarkResult averaged = new MercurizerBenchmarkResult(
                finalLargeBw, finalSmallBw,
                cpuScore, latest.availableProcessors,
                latest.rendererAtBenchmarkTime, latest.driverVersionAtBenchmarkTime,
                latest.benchmarkTimestamp,
                finalRoundTrip, latest.benchmarkConfidenceScore, latest.isLowConfidence,
                latest.largeBufferSizeBytes, latest.smallBufferSizeBytes);
        for (int i = 0; i < n; i++) {
            MercurizerBenchmarkResult r = history.get(i);
            if (r.trianglesPerMs > 0 || r.cpuSingleSectionsPerMs > 0) {
                copyProbes(r, averaged);
                break;
            }
        }
        for (int i = 0; i < n && averaged.mergeShaderNsPerMpx <= 0; i++) {
            if (history.get(i).mergeShaderNsPerMpx > 0) averaged.mergeShaderNsPerMpx = history.get(i).mergeShaderNsPerMpx;
        }
        return averaged;
    }

    public static void copyProbes(MercurizerBenchmarkResult from, MercurizerBenchmarkResult to) {
        to.fillMPixelsPerMs = from.fillMPixelsPerMs;
        to.trianglesPerMs = from.trianglesPerMs;
        to.cpuSingleSectionsPerMs = from.cpuSingleSectionsPerMs;
        to.cpuMultiSectionsPerMs = from.cpuMultiSectionsPerMs;
        to.maxHeapMb = from.maxHeapMb;
        to.benchmarkWidth = from.benchmarkWidth;
        to.benchmarkHeight = from.benchmarkHeight;
        to.mergeShaderNsPerMpx = from.mergeShaderNsPerMpx;
    }
}
