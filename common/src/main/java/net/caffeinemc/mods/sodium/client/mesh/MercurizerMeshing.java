package net.caffeinemc.mods.sodium.client.mesh;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.caffeinemc.mods.sodium.client.MercurizerBenchmarkResult;
import net.caffeinemc.mods.sodium.client.MercurizerConfig;
import net.caffeinemc.mods.sodium.client.MercurizerMobile;
import net.caffeinemc.mods.sodium.client.MercurizerRuntimePolicy;
import net.caffeinemc.mods.sodium.client.MercurizerTuning;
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

    // at render distance 32 with the dial at full: vanilla up to 4 chunks, exact merging up to 16, fast merging beyond
    private static final int EXACT_DIVISOR = 2;

    // every fast section gets built a second time once the camera comes close, which a slow CPU can't afford.
    // An i7 laptop on its iGPU scored anywhere from 279 to 424 and handled the extra builds without more stutters.
    private static final double MIN_CPU_SCORE_FOR_FAST = 250;
    // the rebuilds run on the chunk builder threads, so a dual core with a fast single thread still can't keep up
    private static final double MIN_ALL_THREADS_SECTIONS_FOR_FAST = 20;

    private static volatile int cameraX, cameraZ;
    private static volatile int vanillaRadius = 4, exactRadius = 16;
    // only for comparing ring layouts in tests, 0 means the normal layout
    private static volatile int exactOverride = 0;
    private static volatile int vanillaOverride = 0;

    /**
     * Moves where merging starts, in sections from the camera; 0 goes back to the normal ring.
     */
    public static void setVanillaOverride(int radius) {
        vanillaOverride = radius;
    }

    public static void setExactOverride(int radius) {
        exactOverride = radius;
    }

    // only for the automatic test, null means the CPU score decides
    private static volatile Boolean fastOverride = null;
    // only for the full test, null means the setting or the recommendation decides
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

    // While Sodium's builders have more work than threads, sections that would be merged are built plain first and
    // merged later, so merging never makes chunks show up later. Tested by the jump in the full test.
    private static final Set<Long> DEFERRED = ConcurrentHashMap.newKeySet();
    // sections whose merging only pays beyond (or only up to) some distance, built again once the camera crosses it
    private static final Map<Long, Float> MERGED_UNTIL = new ConcurrentHashMap<>();
    private static final Map<Long, Float> PLAIN_UNTIL = new ConcurrentHashMap<>();
    // a quarter of a section past the line, so one standing on it isn't built again and again
    private static final float PAYOFF_SLACK = 0.25f;
    // deferred sections on their way back: rebuilding them keeps the builders busy, deferring them again would never end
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
        // a Mali-G77 under MobileGlues flew 26% faster with it; if the shaders ever crashed the phone they stay off
        if (MercurizerMobile.isMobile()) return MercurizerMobile.isShaderPatchAllowed();
        // tested: an Intel UHD at 180k triangles/ms gained 18%, a GTX 1650 at 1.2M gained nothing and loaded chunks later
        return MeshingDial.isUseful();
    }

    // only for the full test: true merges every section in the rings, whether it pays off or not
    private static volatile boolean mergeAll = false;

    public static void setMergeAll(boolean all) {
        mergeAll = all;
    }

    public static boolean isMergeAll() {
        return mergeAll;
    }

    /** Only for the full test: false merges right away even while the builders are behind. */
    public static void setDeferAllowed(boolean allowed) {
        deferOverride = allowed;
    }

    /**
     * Render thread, every frame. Sodium only hands its builders about as much as they can take, so the queue
     * itself stays short; all threads busy with jobs still waiting is what falling behind looks like.
     */
    public static void updateBacklog(int busyThreads, int threads, boolean queueEmpty) {
        long now = System.nanoTime();
        if (busyThreads >= threads && !queueEmpty) {
            // half a second without a gap: on a fast CPU the builders fill up for moments all the time while flying,
            // and deferring then only builds every section twice (an RTX 5070 on 26.3 loaded no faster with it)
            if (fullSince == 0) fullSince = now;
            if (now - fullSince > 500_000_000L) {
                backlogged = true;
                calmSince = 0;
            }
        } else if (queueEmpty && busyThreads <= threads / 2) {
            fullSince = 0;
            if (calmSince == 0) calmSince = now;
            // a second without a queue, so a short pause while flying doesn't flood the builders with rebuilds
            if (now - calmSince > 1_000_000_000L) backlogged = false;
        } else {
            fullSince = 0;
            calmSince = 0;
        }
    }

    /** Builder threads: whether a section that would be merged should be built plain for now. */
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

    /** Render thread: once the builders caught up, deferred sections still in the merged rings go into the rebuild queue. */
    public static void collectDeferred() {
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

    /** Builder threads: where merging this section stops (merged) or starts (plain) paying off. */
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
        // on that phone the far ring gained less than exact merging alone, the coarse pass costs too much there
        if (MercurizerMobile.isMobile()) return false;
        MercurizerBenchmarkResult result = MercurizerTuning.getLastResult();
        if (result == null) return true;
        if (result.cpuMultiSectionsPerMs > 0 && result.cpuMultiSectionsPerMs < MIN_ALL_THREADS_SECTIONS_FOR_FAST) return false;
        return result.cpuThroughputMOpsPerSec <= 0 || result.cpuThroughputMOpsPerSec >= MIN_CPU_SCORE_FOR_FAST;
    }

    /**
     * Called once per frame on the render thread. Returns true when the camera moved into another chunk.
     */
    public static boolean updateCamera() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gameRenderer == null) return false;
        Vec3 pos = Models.cameraPosition(mc);
        int x = SectionPos.blockToSectionCoord(pos.x);
        int z = SectionPos.blockToSectionCoord(pos.z);

        int distance = mc.options.getEffectiveRenderDistance();
        MeshingDial.updateView(mc);
        // a phone GPU runs out of pixel throughput, so close terrain, which covers most of the screen, stays unmerged
        // there: on a Mali-G77 starting at half the distance gained 12% standing still against 6%, flying the same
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

    // A pixel compare showed fast merging only softens the shading on terrace steps, and only when amplified, from
    // 64 blocks out. So a fast section coming closer stays as it is until half the exact distance; that also leaves it
    // alone while the camera moves along the ring edge.
    private static boolean closeEnoughToRebuild(int sectionX, int sectionZ) {
        return distance(sectionX, sectionZ) < Math.max(vanillaRadius, exactRadius / 2);
    }

    // chessboard distance, the same shape Minecraft uses for render distance
    private static int distance(int sectionX, int sectionZ) {
        return Math.max(Math.abs(sectionX - cameraX), Math.abs(sectionZ - cameraZ));
    }

    /**
     * Moves the fast sections the camera came close to into the rebuild queue. Render thread only.
     */
    public static void collectRebuilds() {
        recheckPayoff(MERGED_UNTIL, true);
        recheckPayoff(PLAIN_UNTIL, false);
        Iterator<Long> it = SectionMerger.fastSections().iterator();
        while (it.hasNext()) {
            long pos = it.next();
            if (closeEnoughToRebuild(SectionPos.x(pos), SectionPos.z(pos))) {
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

    /**
     * @return the next section to rebuild, or {@link #NO_SECTION} when the queue is empty or this frame's share is used up
     */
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

    // spread over frames instead of all at once when the camera crosses into a new chunk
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

    // fast sections already inside the rebuild range that weren't queued yet, should be zero right after collecting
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
