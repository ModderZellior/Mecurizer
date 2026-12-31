package dev.edonme.mercurizer.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.server.IntegratedServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class MercurizerStutterAnalyzer {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mercurizer");
    private static final long MIN_STUTTER_NS = 25_000_000L;
    private static final double STUTTER_FACTOR = 2.5;
    private static final long LOG_INTERVAL_NS = 10_000_000_000L;
    private static final long JOIN_GRACE_NS = 5_000_000_000L;

    public enum Cause {
        GC("garbage collection"),
        MEMORY("memory nearly full"),
        SERVER("world/server lag"),
        CHUNKS("chunk updates"),
        LIGHT("light updates"),
        PACKETS("data from the server"),
        TICK("game tick"),
        UNKNOWN("unknown (CPU)");

        public final String label;

        Cause(String label) {
            this.label = label;
        }
    }

    private static final List<GarbageCollectorMXBean> GC_BEANS = ManagementFactory.getGarbageCollectorMXBeans().stream()
            .filter(bean -> !bean.getName().endsWith("Cycles")).toList();
    private static final Map<Cause, Integer> counts = new EnumMap<>(Cause.class);

    private static final int NEW_RATE_FRAMES = 3;
    private static int slowFrames = 0;
    private static double averageNs = 0;
    private static long lastGcMs = -1;
    private static long chunkNs = 0;
    private static long lightNs = 0;
    private static long packetNs = 0;
    private static long tickNs = 0;
    private static long lastLogNs = 0;
    private static Cause lastCause = null;
    private static long lastStutterNs = 0;
    private static long lastStutterFrameNs = 0;
    private static int total = 0;
    private static Object lastLevel;
    private static long ignoreUntilNs = 0;

    private MercurizerStutterAnalyzer() {}

    public static boolean isEnabled() {
        return MercurizerConfig.isEnabled(MercurizerConfig.get().stutterAnalysis);
    }

    public static void beginFrame() {
        chunkNs = 0;
        lightNs = 0;
        packetNs = 0;
        tickNs = 0;
    }

    public static void addChunkTime(long ns) {
        chunkNs += ns;
    }

    public static void addLightTime(long ns) {
        lightNs += ns;
    }

    public static void addPacketTime(long ns) {
        packetNs += ns;
    }

    public static void addTickTime(long ns) {
        tickNs += ns;
    }

    public static void onFrameFinished(long frameNs) {
        long gcMs = totalGcMs();
        long gcDeltaMs = lastGcMs < 0 ? 0 : gcMs - lastGcMs;
        lastGcMs = gcMs;

        if (averageNs == 0) {
            averageNs = frameNs;
            return;
        }

        boolean stutter = frameNs > MIN_STUTTER_NS && frameNs > averageNs * STUTTER_FACTOR;
        if (!stutter) {
            slowFrames = 0;
            averageNs += (frameNs - averageNs) * 0.05;
            return;
        }
        if (++slowFrames >= NEW_RATE_FRAMES) {
            averageNs = frameNs;
            return;
        }
        if (!isEnabled() || MercurizerTrial.isRunning()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.gui.overlay() != null) return;
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            ignoreUntilNs = System.nanoTime() + JOIN_GRACE_NS;
        }
        if (System.nanoTime() < ignoreUntilNs) return;

        Cause cause = classify(frameNs, gcDeltaMs * 1_000_000L);
        counts.merge(cause, 1, Integer::sum);
        total++;
        lastCause = cause;
        lastStutterNs = System.nanoTime();
        lastStutterFrameNs = frameNs;

        if (lastStutterNs - lastLogNs > LOG_INTERVAL_NS) {
            lastLogNs = lastStutterNs;
            LOGGER.info("[Mercurizer] Stutter: {} ms frame (normal {} ms), likely cause: {}",
                    String.format("%.1f", frameNs / 1_000_000.0),
                    String.format("%.1f", averageNs / 1_000_000.0),
                    cause.label);
        }
    }

    private static Cause classify(long frameNs, long gcNs) {
        long extraNs = (long) (frameNs - averageNs);
        if (gcNs > 5_000_000L && gcNs > extraNs * 0.4) return Cause.GC;

        Runtime rt = Runtime.getRuntime();
        long used = rt.totalMemory() - rt.freeMemory();
        if (used > rt.maxMemory() * 0.92) return Cause.MEMORY;

        if (chunkNs > extraNs * 0.4) return Cause.CHUNKS;
        if (lightNs > extraNs * 0.4) return Cause.LIGHT;

        IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
        if (server != null && server.getCurrentSmoothedTickTime() > 50.0f) return Cause.SERVER;
        if (packetNs > extraNs * 0.4) return Cause.PACKETS;
        if (tickNs > extraNs * 0.4) return Cause.TICK;

        return Cause.UNKNOWN;
    }

    private static long totalGcMs() {
        long sum = 0;
        for (GarbageCollectorMXBean bean : GC_BEANS) {
            long t = bean.getCollectionTime();
            if (t > 0) sum += t;
        }
        return sum;
    }

    public static int getTotal() {
        return total;
    }

    public static int getCount(Cause cause) {
        return counts.getOrDefault(cause, 0);
    }

    public static Cause getLastCause() {
        return lastCause;
    }

    public static long getLastStutterAgeMs() {
        return lastCause == null ? -1 : (System.nanoTime() - lastStutterNs) / 1_000_000L;
    }

    public static long getLastStutterFrameNs() {
        return lastStutterFrameNs;
    }

    public static String getSummary() {
        if (total == 0) return I18n.get("mercurizer.stutter.none");
        Cause top = Cause.GC;
        for (Cause c : Cause.values()) {
            if (getCount(c) > getCount(top)) top = c;
        }
        return I18n.get(total == 1 ? "mercurizer.stutter.one" : "mercurizer.stutter.many", total, I18n.get("mercurizer.stutter." + top.name().toLowerCase(Locale.ROOT)), getCount(top));
    }
}
