package dev.edonme.mercurizer.client.mesh;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import dev.edonme.mercurizer.client.MercurizerBenchmarkResult;
import dev.edonme.mercurizer.client.MercurizerConfig;
import dev.edonme.mercurizer.client.MercurizerMobile;
import dev.edonme.mercurizer.client.MercurizerRuntimePolicy;
import dev.edonme.mercurizer.client.MercurizerTuning;
import net.minecraft.client.Minecraft;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;

import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public final class MercurizerMeshing {
    public enum Mode { OFF, EXACT, FAST }

    public static final long NO_SECTION = Long.MIN_VALUE;

    private static final int EXACT_DIVISOR = 2;

    private static final double MIN_CPU_SCORE_FOR_FAST = 250;
    private static final double MIN_ALL_THREADS_SECTIONS_FOR_FAST = 20;

    private static volatile int cameraX, cameraZ;
    private static volatile int vanillaRadius = 4, exactRadius = 16;
    private static volatile int exactOverride = 0;
    private static volatile int vanillaOverride = 0;

    public static void setVanillaOverride(int radius) {
        vanillaOverride = radius;
    }

    public static void setExactOverride(int radius) {
        exactOverride = radius;
    }

    private static volatile Boolean fastOverride = null;
    private static volatile Boolean enabledOverride = null;

    public static void setEnabledOverride(Boolean enabled) {
        enabledOverride = enabled;
    }

    public static void setFastOverride(Boolean allowed) {
        fastOverride = allowed;
    }

    private static final LongArrayFIFOQueue pending = new LongArrayFIFOQueue();
    private static final LongOpenHashSet pendingSet = new LongOpenHashSet();
    private static double rebuildTokens = 0;
    private static long lastRebuildTick = 0;
    private static final AtomicLong rebuilds = new AtomicLong();

    private static final Set<Long> DEFERRED = ConcurrentHashMap.newKeySet();
    private static final Map<Long, Float> MERGED_UNTIL = new ConcurrentHashMap<>();
    private static final Map<Long, Float> PLAIN_UNTIL = new ConcurrentHashMap<>();
    private static final float PAYOFF_SLACK = 0.25f;
    private static final Set<Long> RETURNING = ConcurrentHashMap.newKeySet();
    private static volatile boolean backlogged;
    private static long calmSince;
    private static long fullSince;
    private static volatile boolean deferOverride = true;

    private MercurizerMeshing() {}

    public static boolean isEnabled() {
        if (MercurizerRuntimePolicy.isStockSodium()) return false;
        Boolean forced = enabledOverride;
        if (forced != null) return forced;
        Boolean configured = MercurizerConfig.get().distanceMeshing;
        return configured != null ? configured : isRecommended();
    }

    public static boolean isRecommended() {
        if (MercurizerMobile.isMobile()) return MercurizerMobile.isShaderPatchAllowed();
        return MeshingDial.isUseful();
    }

    private static volatile boolean mergeAll = false;

    public static void setMergeAll(boolean all) {
        mergeAll = all;
    }

    public static boolean isMergeAll() {
        return mergeAll;
    }

    public static void setDeferAllowed(boolean allowed) {
        deferOverride = allowed;
    }

    public static void updateBacklog(int busyThreads, int threads, boolean queueEmpty) {
        long now = System.nanoTime();
        if (busyThreads >= threads && !queueEmpty) {
            if (fullSince == 0) fullSince = now;
            if (now - fullSince > 500_000_000L) {
                backlogged = true;
                calmSince = 0;
            }
        } else if (queueEmpty && busyThreads <= threads / 2) {
            fullSince = 0;
            if (calmSince == 0) calmSince = now;
            if (now - calmSince > 1_000_000_000L) backlogged = false;
        } else {
            fullSince = 0;
            calmSince = 0;
        }
    }

    public static boolean shouldDefer(long section) {
        if (RETURNING.remove(section)) return false;
        if (!backlogged || !deferOverride) return false;
        DEFERRED.add(section);
        MeshingDial.recordDeferred();
        return true;
    }

    public static void merged(long section) {
        DEFERRED.remove(section);
    }

    public static void collectDeferred() {
        collectLeaves();
        if (backlogged || DEFERRED.isEmpty()) return;
        Iterator<Long> it = DEFERRED.iterator();
        while (it.hasNext()) {
            long pos = it.next();
            it.remove();
            if (distance(SectionPos.x(pos), SectionPos.z(pos)) >= vanillaRadius && pendingSet.add(pos)) {
                RETURNING.add(pos);
                pending.enqueue(pos);
            }
        }
    }

    public static void notePayoff(long section, boolean merged, double payoff) {
        if (merged) {
            PLAIN_UNTIL.remove(section);
            MERGED_UNTIL.put(section, (float) payoff);
        } else {
            MERGED_UNTIL.remove(section);
            if (payoff < Float.MAX_VALUE) PLAIN_UNTIL.put(section, (float) payoff);
            else PLAIN_UNTIL.remove(section);
        }
    }

    public static int distanceTo(int sectionX, int sectionZ) {
        return distance(sectionX, sectionZ);
    }

    public static boolean isBacklogged() {
        return backlogged;
    }

    public static int getDeferredCount() {
        return DEFERRED.size();
    }

    public static boolean isFastAllowed() {
        Boolean forced = fastOverride;
        if (forced != null) return forced;
        if (MercurizerMobile.isMobile()) return false;
        MercurizerBenchmarkResult result = MercurizerTuning.getLastResult();
        if (result == null) return true;
        if (result.cpuMultiSectionsPerMs > 0 && result.cpuMultiSectionsPerMs < MIN_ALL_THREADS_SECTIONS_FOR_FAST) return false;
        return result.cpuThroughputMOpsPerSec <= 0 || result.cpuThroughputMOpsPerSec >= MIN_CPU_SCORE_FOR_FAST;
    }

    public static boolean updateCamera() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gameRenderer == null) return false;
        Vec3 pos = Models.cameraPosition(mc);
        int x = SectionPos.blockToSectionCoord(pos.x);
        int z = SectionPos.blockToSectionCoord(pos.z);

        int distance = mc.options.getEffectiveRenderDistance();
        MeshingDial.updateView(mc);
        int normalStart = MercurizerMobile.isMobile() ? distance / 2 : MeshingDial.startRadius(distance);
        vanillaRadius = vanillaOverride > 0 ? vanillaOverride : Math.max(1, normalStart);
        exactRadius = exactOverride > 0 ? exactOverride : Math.max(vanillaRadius + 1, distance / EXACT_DIVISOR);

        if (x == cameraX && z == cameraZ) return false;
        cameraX = x;
        cameraZ = z;
        return true;
    }

    public static Mode modeFor(SectionPos section) {
        return modeAt(section.x(), section.z());
    }

    public static Mode modeAt(int sectionX, int sectionZ) {
        if (!isEnabled()) return Mode.OFF;
        int d = distance(sectionX, sectionZ);
        if (d < vanillaRadius) return Mode.OFF;
        if (d < exactRadius || !isFastAllowed()) return Mode.EXACT;
        return Mode.FAST;
    }

    private static boolean closeEnoughToRebuild(int sectionX, int sectionZ) {
        return distance(sectionX, sectionZ) < Math.max(vanillaRadius, exactRadius / 2);
    }

    private static int distance(int sectionX, int sectionZ) {
        return Math.max(Math.abs(sectionX - cameraX), Math.abs(sectionZ - cameraZ));
    }

    public static void collectRebuilds() {
        recheckPayoff(MERGED_UNTIL, true);
        recheckPayoff(PLAIN_UNTIL, false);
        Iterator<Long> leaves = DistantLeaves.thinned().iterator();
        while (leaves.hasNext()) {
            long pos = leaves.next();
            if (DistantLeaves.tooClose(distance(SectionPos.x(pos), SectionPos.z(pos)))) {
                leaves.remove();
                if (pendingSet.add(pos)) pending.enqueue(pos);
            }
        }
        Iterator<Long> it = SectionMerger.fastSections().iterator();
        while (it.hasNext()) {
            long pos = it.next();
            if (closeEnoughToRebuild(SectionPos.x(pos), SectionPos.z(pos))) {
                it.remove();
                if (pendingSet.add(pos)) pending.enqueue(pos);
            }
        }
    }

    private static long lastLeavesCheck;

    private static void collectLeaves() {
        long now = System.nanoTime();
        if (now - lastLeavesCheck < 500_000_000L || DistantLeaves.whole().isEmpty()) return;
        lastLeavesCheck = now;
        int limit = Minecraft.getInstance().options.getEffectiveRenderDistance() + 1;
        Iterator<Map.Entry<Long, Long>> it = DistantLeaves.whole().entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Long, Long> e = it.next();
            long pos = e.getKey();
            int d = distance(SectionPos.x(pos), SectionPos.z(pos));
            if (d > limit) {
                it.remove();
            } else if (!DistantLeaves.farAgain(d)) {
                e.setValue(0L);
            } else if (e.getValue() == 0) {
                e.setValue(now);
            } else if (DistantLeaves.farLongEnough(e.getValue(), now)) {
                it.remove();
                if (pendingSet.add(pos)) pending.enqueue(pos);
            }
        }
    }

    private static void recheckPayoff(Map<Long, Float> sections, boolean merged) {
        Iterator<Map.Entry<Long, Float>> it = sections.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Long, Float> e = it.next();
            long pos = e.getKey();
            int d = distance(SectionPos.x(pos), SectionPos.z(pos));
            boolean crossed = merged ? d < e.getValue() - PAYOFF_SLACK : d > e.getValue() + PAYOFF_SLACK;
            if (crossed) {
                it.remove();
                if (pendingSet.add(pos)) pending.enqueue(pos);
            }
        }
    }

    public static long nextRebuild() {
        long now = System.nanoTime();
        if (lastRebuildTick == 0) lastRebuildTick = now;
        rebuildTokens = Math.min(rebuildsPerSecond(), rebuildTokens + (now - lastRebuildTick) / 1e9 * rebuildsPerSecond());
        lastRebuildTick = now;
        if (pending.isEmpty() || rebuildTokens < 1) return NO_SECTION;
        rebuildTokens -= 1;
        long pos = pending.dequeueLong();
        pendingSet.remove(pos);
        rebuilds.incrementAndGet();
        return pos;
    }

    private static double rebuildsPerSecond() {
        MercurizerBenchmarkResult result = MercurizerTuning.getLastResult();
        double score = result != null && result.cpuThroughputMOpsPerSec > 0 ? result.cpuThroughputMOpsPerSec : 400;
        return Math.max(60, Math.min(600, score * 0.5));
    }

    public static void forgetPending() {
        pending.clear();
        pendingSet.clear();
        DEFERRED.clear();
        MERGED_UNTIL.clear();
        PLAIN_UNTIL.clear();
        RETURNING.clear();
    }

    public static long getRebuildCount() {
        return rebuilds.get();
    }

    public static int getPendingRebuilds() {
        return pending.size();
    }

    public static int countStaleFastSections() {
        int stale = 0;
        for (long pos : SectionMerger.fastSections()) {
            if (closeEnoughToRebuild(SectionPos.x(pos), SectionPos.z(pos))) stale++;
        }
        return stale;
    }

    public static int getVanillaRadius() { return vanillaRadius; }
    public static int getExactRadius() { return exactRadius; }
}
