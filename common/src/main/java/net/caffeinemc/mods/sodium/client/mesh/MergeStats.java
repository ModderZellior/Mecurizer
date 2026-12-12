package net.caffeinemc.mods.sodium.client.mesh;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class MergeStats {
    private static final Map<Long, long[]> SECTIONS = new ConcurrentHashMap<>();

    private static long[] totals = new long[4];
    private static long summedAt;

    private MergeStats() {
    }

    public static void record(long section, int faces, int quads, int vertexBytes) {
        SECTIONS.put(section, new long[]{faces, quads, vertexBytes});
    }

    public static void forget(long section) {
        SECTIONS.remove(section);
    }

    public static void clear() {
        SECTIONS.clear();
    }

    public static long[] totals() {
        long now = System.currentTimeMillis();
        if (now - summedAt > 1000) {
            long[] t = new long[4];
            for (long[] s : SECTIONS.values()) {
                t[0] += s[0];
                t[1] += s[1];
                t[2] += s[0] * 4 * s[2];
                t[3] += s[1] * 4 * s[2];
            }
            totals = t;
            summedAt = now;
        }
        return totals;
    }
}
