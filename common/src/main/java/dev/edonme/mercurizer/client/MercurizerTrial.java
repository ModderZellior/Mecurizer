package dev.edonme.mercurizer.client;

import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public abstract class MercurizerTrial {
    private static final long MIN_SETTLE_NS = 1_500_000_000L, MAX_SETTLE_NS = 20_000_000_000L, CALM_NS = 700_000_000L;
    private static final long MESSAGE_INTERVAL_NS = 500_000_000L;

    private static MercurizerTrial current;

    private final String name;
    private final long measureNs;
    private int round;
    private boolean measuring;
    private long phaseStart, calmSince, lastMessage;
    private long[] frames = new long[1024];
    private int frameCount;
    private Vec3 position;
    private float yaw, pitch;
    private boolean vsync;
    private int fpsLimit;
    private int windowWidth, windowHeight;
    private int loadedChunks;
    private InactivityFpsLimit inactivityLimit;

    protected MercurizerTrial(String name, long measureNs) {
        this.name = name;
        this.measureNs = measureNs;
    }

    protected abstract int rounds();

    protected abstract void prepare(Minecraft mc, int round);

    protected abstract void record(int round, double[] result);

    protected abstract void restore(Minecraft mc);

    protected abstract List<Component> summary();

    protected void finished(Minecraft mc) {
    }

    public static boolean isRunning() {
        return current != null;
    }

    public static void start(MercurizerTrial trial) {
        Minecraft mc = Minecraft.getInstance();
        if (current != null || mc.level == null || mc.player == null) return;
        if (trial.rounds() == 0) {
            for (Component line : trial.summary()) say(mc.player, line);
            return;
        }
        current = trial;
        trial.begin(mc);
    }

    public static void onFrame(long frameNs) {
        if (current != null) current.frame(Minecraft.getInstance(), frameNs);
    }

    private void begin(Minecraft mc) {
        this.vsync = mc.options.enableVsync().get();
        this.fpsLimit = mc.options.framerateLimit().get();
        this.inactivityLimit = mc.options.inactivityFpsLimit().get();
        mc.options.enableVsync().set(false);
        mc.options.framerateLimit().set(MercurizerBottleneck.unlimitedFps());
        mc.options.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED);
        this.position = mc.player.position();
        this.yaw = mc.player.getYRot();
        this.pitch = mc.player.getXRot();
        this.windowWidth = mc.getWindow().getWidth();
        this.windowHeight = mc.getWindow().getHeight();
        settle(mc);
    }

    private void frame(Minecraft mc, long frameNs) {
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null) {
            stop(mc);
            return;
        }
        if (mc.gui.screen() != null || moved(player) || resized(mc)) {
            stop(mc);
            say(player, Component.translatable("mercurizer.trial.stopped"));
            return;
        }
        long now = System.nanoTime();
        if (now - this.lastMessage > MESSAGE_INTERVAL_NS) {
            this.lastMessage = now;
            player.sendOverlayMessage(Component.translatable("mercurizer.trial.progress", Component.translatable(this.name), this.round + 1, rounds()));
        }
        if (!this.measuring) {
            waitForChunks(mc, now);
            return;
        }
        if (this.frameCount == this.frames.length) this.frames = Arrays.copyOf(this.frames, this.frameCount * 2);
        this.frames[this.frameCount++] = frameNs;
        if (now - this.phaseStart > this.measureNs) finishRound(mc, player);
    }

    private void waitForChunks(Minecraft mc, long now) {
        int chunks = mc.level.getChunkSource().getLoadedChunksCount();
        SodiumWorldRenderer renderer = SodiumWorldRenderer.instanceNullable();
        if (renderer == null || !renderer.isTerrainRenderComplete() || chunks != this.loadedChunks) this.calmSince = now;
        this.loadedChunks = chunks;
        long waited = now - this.phaseStart;
        if (waited > MAX_SETTLE_NS || waited > MIN_SETTLE_NS && now - this.calmSince > CALM_NS) {
            this.measuring = true;
            this.phaseStart = now;
            this.frameCount = 0;
        }
    }

    private boolean resized(Minecraft mc) {
        return mc.getWindow().getWidth() != this.windowWidth || mc.getWindow().getHeight() != this.windowHeight;
    }

    private boolean moved(LocalPlayer player) {
        return player.position().distanceToSqr(this.position) > 1
                || Math.abs(player.getYRot() - this.yaw) > 5 || Math.abs(player.getXRot() - this.pitch) > 5;
    }

    private void settle(Minecraft mc) {
        prepare(mc, this.round);
        this.measuring = false;
        this.phaseStart = this.calmSince = System.nanoTime();
    }

    private void finishRound(Minecraft mc, LocalPlayer player) {
        record(this.round, speed(this.frames, this.frameCount));
        if (++this.round < rounds()) {
            settle(mc);
            return;
        }
        stop(mc);
        for (Component line : summary()) say(player, line);
        finished(mc);
    }

    private void stop(Minecraft mc) {
        current = null;
        restore(mc);
        mc.options.enableVsync().set(this.vsync);
        mc.options.framerateLimit().set(this.fpsLimit);
        mc.options.inactivityFpsLimit().set(this.inactivityLimit);
        mc.options.save();
        if (mc.player != null) mc.player.sendOverlayMessage(Component.empty());
    }

    private static void say(LocalPlayer player, Component text) {
        player.sendSystemMessage(Component.literal("[Mercurizer] ").append(text));
    }

    protected static void rebuildChunks(Minecraft mc) {
        if (mc.level != null) {
            mc.levelRenderer.invalidateCompiledGeometry(mc.level, mc.options, mc.gameRenderer.mainCamera(), mc.getBlockColors());
        }
    }

    private static double[] speed(long[] times, int count) {
        long[] sorted = Arrays.copyOf(times, count);
        Arrays.sort(sorted);
        int worst = Math.max(1, count / 100);
        long total = 0, worstTotal = 0;
        for (int i = 0; i < count; i++) {
            total += sorted[i];
            if (i >= count - worst) worstTotal += sorted[i];
        }
        return new double[]{count * 1e9 / Math.max(1, total), worst * 1e9 / Math.max(1, worstTotal)};
    }

    protected static double average(List<double[]> results, int column) {
        return results.stream().mapToDouble(result -> result[column]).average().orElse(0);
    }

    protected record Difference(double gain, double error) {
        static Difference between(List<double[]> with, List<double[]> without, int column) {
            double[] gains = new double[with.size()];
            for (int i = 0; i < gains.length; i++) gains[i] = with.get(i)[column] / without.get(i)[column] - 1;
            double mean = Arrays.stream(gains).average().orElse(0);
            double squares = Arrays.stream(gains).map(gain -> (gain - mean) * (gain - mean)).sum();
            return new Difference(mean, Math.sqrt(squares / (gains.length - 1) / gains.length));
        }

        boolean isClear(double factor) {
            return Math.abs(this.gain) > factor * this.error;
        }

        String percent() {
            return String.format(Locale.ROOT, "%+.1f%%", this.gain * 100);
        }
    }
}
