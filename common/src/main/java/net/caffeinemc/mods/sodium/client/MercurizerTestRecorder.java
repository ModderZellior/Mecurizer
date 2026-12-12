package net.caffeinemc.mods.sodium.client;

import net.caffeinemc.mods.sodium.client.mesh.MercurizerMeshing;
import net.caffeinemc.mods.sodium.client.mesh.MergeStats;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugFact;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.Writer;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;

/**
 * Writes what the game is doing to mercurizer/test-report.txt every few seconds, so testers on other hardware
 * can send one file instead of a pile of screenshots.
 */
public final class MercurizerTestRecorder {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mercurizer");
    private static final long INTERVAL_NS = 5_000_000_000L;
    private static final int MAX_FRAMES = 20_000;

    private static boolean recording = false;
    private static long windowStart = 0;
    private static final long[] frames = new long[MAX_FRAMES];
    private static int frameCount = 0;

    private MercurizerTestRecorder() {}

    public static boolean isRecording() {
        return recording;
    }

    public static void setRecording(boolean on) {
        if (on == recording) return;
        recording = on;
        frameCount = 0;
        windowStart = 0;
        if (on) {
            writeHeader();
        } else {
            append("--- recording stopped " + now() + "\n");
        }
    }

    public static void onFrameFinished(long frameNs) {
        if (!recording) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) {
            windowStart = 0;
            frameCount = 0;
            return;
        }
        long time = System.nanoTime();
        if (windowStart == 0) windowStart = time;
        if (frameCount < MAX_FRAMES) frames[frameCount++] = frameNs;
        if (time - windowStart >= INTERVAL_NS) {
            writeSample(mc);
            windowStart = time;
            frameCount = 0;
        }
    }

    public static void note(String line) {
        append(now() + " " + line + "\n");
    }

    private static void writeSample(Minecraft mc) {
        if (frameCount < 5) return;
        long[] sorted = Arrays.copyOf(frames, frameCount);
        long total = 0;
        for (long f : sorted) total += f;
        Arrays.sort(sorted);
        int worst = Math.max(1, frameCount / 100);
        long worstSum = 0;
        for (int i = frameCount - worst; i < frameCount; i++) worstSum += sorted[i];

        double fps = frameCount / (total / 1e9);
        double low = 1e9 / (worstSum / (double) worst);
        double maxMs = sorted[frameCount - 1] / 1e6;
        long[] merge = MergeStats.totals();
        long[] gc = MercurizerReportInfo.gcTotals();
        Runtime rt = Runtime.getRuntime();
        long usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
        double speed = mc.player != null ? mc.player.getDeltaMovement().horizontalDistance() * 20 : 0;

        append(String.format("%s fps=%.0f low1=%.0f max_ms=%.1f limited_by=%s gpu_idle=%.0f%% swap=%.0f%% meshing=%s faces=%d quads=%d"
                        + " rd=%d visible=%s speed=%.0f b/s ram=%d/%d MB gc=%d/%d ms upload=%.1f%% stutters=%d last_cause=%s%n",
                now(), fps, low, maxMs, MercurizerBottleneck.getKind(), MercurizerBottleneck.getGpuIdle() * 100, MercurizerBottleneck.getSwapShare() * 100,
                MercurizerMeshing.isEnabled() ? "on" : "off", merge[0], merge[1],
                mc.options.getEffectiveRenderDistance(), visibleSections(),
                speed, usedMb, rt.maxMemory() / (1024 * 1024), gc[0], gc[1], MercurizerTuning.getUploadFraction() * 100, MercurizerStutterAnalyzer.getTotal(),
                MercurizerStutterAnalyzer.getLastCause() != null ? MercurizerStutterAnalyzer.getLastCause().name() : "none"));
    }

    // Sodium hands out debug facts now; rebuild the old "C: visible/total" text from them
    public static String chunksText(SodiumWorldRenderer renderer) {
        StringBuilder sb = new StringBuilder();
        renderer.getChunksDebugString((key, fact) -> {
            if (key.equals("Chunk Sections")) {
                DebugFact f = new DebugFact();
                fact.accept(f);
                sb.append("C: ").append(f.result().getString().replace(" ", ""));
            }
        });
        return sb.toString();
    }

    private static String visibleSections() {
        SodiumWorldRenderer renderer = SodiumWorldRenderer.instanceNullable();
        if (renderer == null) return "?";
        String text = chunksText(renderer);
        int start = text.indexOf("C: ");
        int end = start >= 0 ? text.indexOf('/', start) : -1;
        return start >= 0 && end > start ? text.substring(start + 3, end) : "?";
    }

    private static void writeHeader() {
        StringBuilder sb = new StringBuilder();
        sb.append("=== Mercurizer test report, started ").append(now()).append(" ===\n");
        for (String line : MercurizerReportInfo.lines()) sb.append(line).append('\n');
        append(sb.toString());
        LOGGER.info("[Mercurizer] Recording test data to {}", file());
    }

    private static File file() {
        return new File(new File(Minecraft.getInstance().gameDirectory, "mercurizer"), "test-report.txt");
    }

    private static void append(String text) {
        File file = file();
        File dir = file.getParentFile();
        if (!dir.exists() && !dir.mkdirs()) return;
        try (Writer writer = new FileWriter(file, true)) {
            writer.write(text);
        } catch (IOException e) {
            LOGGER.warn("[Mercurizer] Could not write test report: {}", e.getMessage());
        }
    }

    private static String now() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }
}
