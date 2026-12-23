package dev.edonme.mercurizer.client.mesh;

import dev.edonme.mercurizer.client.MercurizerConfig;
import dev.edonme.mercurizer.client.MercurizerRuntimePolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class DistantLeaves {
    private static final int FAR = 4, NEAR = 3;
    private static final int AGAIN = 6;
    private static final long AGAIN_NS = 3_000_000_000L;

    private static final Set<Long> THINNED = ConcurrentHashMap.newKeySet();
    private static final Map<Long, Long> WHOLE = new ConcurrentHashMap<>();
    private static final ThreadLocal<DistantLeaves> INSTANCE = ThreadLocal.withInitial(DistantLeaves::new);
    private static volatile Boolean forced;

    private final BlockPos.MutableBlockPos neighbour = new BlockPos.MutableBlockPos();
    private boolean thin;
    private boolean dropped;
    private boolean watch;
    private boolean whole;
    private long section;

    private DistantLeaves() {
    }

    public static DistantLeaves get() {
        return INSTANCE.get();
    }

    public static boolean enabled() {
        if (MercurizerRuntimePolicy.isStockSodium()) return false;
        Boolean test = forced;
        if (test != null) return test;
        Boolean configured = MercurizerConfig.get().distantLeaves;
        return configured == null || configured;
    }

    public static void force(Boolean on) {
        forced = on;
    }

    void begin(SectionPos pos, int distance) {
        section = pos.asLong();
        boolean on = enabled();
        thin = distance >= FAR && on;
        watch = distance < FAR && on;
        dropped = false;
        whole = false;
    }

    void finish() {
        if (dropped) THINNED.add(section);
        else THINNED.remove(section);
        if (whole) WHOLE.put(section, 0L);
        else WHOLE.remove(section);
        thin = false;
        watch = false;
    }

    public boolean keep(BlockGetter level, BlockState state, BlockPos pos, Direction side) {
        if (!thin && (!watch || whole) || level == null || !(state.getBlock() instanceof LeavesBlock)) return true;
        if (!(level.getBlockState(neighbour.setWithOffset(pos, side)).getBlock() instanceof LeavesBlock)) return true;
        if (!thin) {
            whole = true;
            return true;
        }
        dropped = true;
        return false;
    }

    static Set<Long> thinned() {
        return THINNED;
    }

    static Map<Long, Long> whole() {
        return WHOLE;
    }

    static boolean farAgain(int distance) {
        return distance >= AGAIN;
    }

    static boolean farLongEnough(long since, long now) {
        return now - since > AGAIN_NS;
    }

    static boolean tooClose(int distance) {
        return distance < NEAR;
    }
}
