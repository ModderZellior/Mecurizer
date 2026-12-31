package dev.edonme.mercurizer.client;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class MercurizerComparison extends MercurizerTrial {
    private static final int WARMUP = 2, PAIRS = 8;
    private static final long MEASURE_NS = 3_000_000_000L;
    private static final double CLEAR = 3, UNSTEADY = 0.03;

    private static volatile boolean sodiumOnly;
    private static Component lastResult;

    private final List<double[]> mercurizer = new ArrayList<>(), sodium = new ArrayList<>();

    public MercurizerComparison() {
        super("mercurizer.options.compare", MEASURE_NS);
    }

    public static boolean isSodiumOnly() {
        return sodiumOnly;
    }

    public static Component lastResult() {
        return lastResult;
    }

    private static boolean usesMercurizer(int round) {
        int i = round - WARMUP;
        return i < 0 ? round % 2 == 0 : (i % 2 == 0) == (i / 2 % 2 == 0);
    }

    @Override
    protected int rounds() {
        return WARMUP + PAIRS * 2;
    }

    @Override
    protected void prepare(Minecraft mc, int round) {
        sodiumOnly = !usesMercurizer(round);
        rebuildChunks(mc);
    }

    @Override
    protected void record(int round, double[] result) {
        if (round >= WARMUP) (usesMercurizer(round) ? this.mercurizer : this.sodium).add(result);
    }

    @Override
    protected void restore(Minecraft mc) {
        sodiumOnly = false;
        rebuildChunks(mc);
    }

    @Override
    protected List<Component> summary() {
        lastResult = Component.translatable("mercurizer.compare.result", fps(this.mercurizer, 0), fps(this.sodium, 0), verdict(0),
                fps(this.mercurizer, 1), fps(this.sodium, 1), verdict(1));
        boolean steady = Difference.between(this.mercurizer, this.sodium, 0).error() < UNSTEADY;
        return steady ? List.of(lastResult) : List.of(lastResult, Component.translatable("mercurizer.compare.unsteady"));
    }

    private static String fps(List<double[]> results, int column) {
        return String.valueOf(Math.round(average(results, column)));
    }

    private Component verdict(int column) {
        Difference difference = Difference.between(this.mercurizer, this.sodium, column);
        if (difference.isClear(CLEAR)) return Component.literal(difference.percent());
        return Component.translatable("mercurizer.compare.unclear", difference.percent(), String.format(Locale.ROOT, "%.1f%%", difference.error() * 200));
    }
}
