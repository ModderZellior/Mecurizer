package dev.edonme.mercurizer.client;

import net.minecraft.client.CloudStatus;
import net.minecraft.client.GraphicsPreset;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class MercurizerCostFinder extends MercurizerTrial {
    private static final int WARMUP = 1, PAIRS = 5, ROUNDS = PAIRS * 2;
    private static final long MEASURE_NS = 2_000_000_000L;
    private static final double CLEAR = 4, MIN_GAIN = 0.02;
    private static final int MIN_RENDER_DISTANCE = 6;

    private static List<Component> lastResult = List.of();
    private static List<MercurizerSavedSettings.Choice<?>> lastChoices = List.of();

    private final List<Change<?>> changes = new ArrayList<>();
    private final GraphicsPreset preset;

    public MercurizerCostFinder() {
        super("mercurizer.options.costs", MEASURE_NS);
        Options options = Minecraft.getInstance().options;
        this.preset = options.graphicsPreset().get();
        int distance = Math.min(options.renderDistance().get(), options.getEffectiveRenderDistance());
        int shorter = Math.max(MIN_RENDER_DISTANCE, distance * 3 / 4);
        if (shorter < distance) {
            this.changes.add(new Change<>("renderDistance", Component.translatable("mercurizer.costs.render_distance", shorter, distance), options.renderDistance(), shorter, false));
        }
        if (options.cloudStatus().get() != CloudStatus.OFF) {
            this.changes.add(new Change<>("clouds", Component.translatable("mercurizer.costs.clouds"), options.cloudStatus(), CloudStatus.OFF, false));
        }
        if (options.improvedTransparency().get()) {
            this.changes.add(new Change<>("transparency", Component.translatable("mercurizer.costs.transparency"), options.improvedTransparency(), false, true));
        }
        if (options.entityShadows().get()) {
            this.changes.add(new Change<>("entityShadows", Component.translatable("mercurizer.costs.entity_shadows"), options.entityShadows(), false, false));
        }
        if (options.entityDistanceScaling().get() > 0.5) {
            this.changes.add(new Change<>("entityDistance", Component.translatable("mercurizer.costs.entity_distance"), options.entityDistanceScaling(), 0.5, false));
        }
    }

    public static List<Component> lastResult() {
        return lastResult;
    }

    static List<MercurizerSavedSettings.Choice<?>> choices() {
        return lastChoices.stream().filter(MercurizerSavedSettings.Choice::isOpen).toList();
    }

    @Override
    protected void finished(Minecraft mc) {
        if (!choices().isEmpty()) mc.setScreenAndShow(new MercurizerCostScreen(null));
    }

    @Override
    protected int rounds() {
        return this.changes.isEmpty() ? 0 : WARMUP + this.changes.size() * ROUNDS;
    }

    private static boolean isChanged(int step) {
        return (step % 2 == 1) == (step / 2 % 2 == 0);
    }

    @Override
    protected void prepare(Minecraft mc, int round) {
        if (round < WARMUP) return;
        int step = round - WARMUP;
        for (int i = 0; i < this.changes.size(); i++) {
            this.changes.get(i).apply(mc, i == step / ROUNDS && isChanged(step % ROUNDS));
        }
    }

    @Override
    protected void record(int round, double[] result) {
        if (round < WARMUP) return;
        int step = round - WARMUP;
        Change<?> change = this.changes.get(step / ROUNDS);
        (isChanged(step % ROUNDS) ? change.after : change.before).add(result);
    }

    @Override
    protected void restore(Minecraft mc) {
        for (Change<?> change : this.changes) change.apply(mc, false);
        if (this.preset != GraphicsPreset.CUSTOM) mc.options.graphicsPreset().set(this.preset);
    }

    @Override
    protected List<Component> summary() {
        List<Component> lines = new ArrayList<>();
        if (this.changes.isEmpty()) return List.of(Component.translatable("mercurizer.costs.nothing"));
        this.changes.stream().filter(Change::helps).sorted(Comparator.comparingDouble(change -> -change.difference().gain()))
                .forEach(change -> lines.add(Component.translatable("mercurizer.costs.line", change.label, change.difference().percent())));
        lines.add(0, Component.translatable(lines.isEmpty() ? "mercurizer.costs.nothing" : "mercurizer.costs.title"));
        lastResult = List.copyOf(lines);
        lastChoices = this.changes.stream().filter(Change::helps).<MercurizerSavedSettings.Choice<?>>map(Change::choice).toList();
        return lastResult;
    }

    private static final class Change<T> {
        private final String key;
        private final Component label;
        private final OptionInstance<T> option;
        private final T original, cheaper;
        private final boolean needsRebuild;
        private final List<double[]> before = new ArrayList<>(), after = new ArrayList<>();

        private Change(String key, Component label, OptionInstance<T> option, T cheaper, boolean needsRebuild) {
            this.key = key;
            this.label = label;
            this.option = option;
            this.original = option.get();
            this.cheaper = cheaper;
            this.needsRebuild = needsRebuild;
        }

        private void apply(Minecraft mc, boolean on) {
            T value = on ? this.cheaper : this.original;
            if (this.option.get().equals(value)) return;
            this.option.set(value);
            if (this.needsRebuild) rebuildChunks(mc);
        }

        private MercurizerSavedSettings.Choice<T> choice() {
            return new MercurizerSavedSettings.Choice<>(this.key, this.option, this.cheaper);
        }

        private Difference difference() {
            return Difference.between(this.after, this.before, 0);
        }

        private boolean helps() {
            Difference difference = difference();
            return difference.gain() > MIN_GAIN && difference.isClear(CLEAR);
        }
    }
}
