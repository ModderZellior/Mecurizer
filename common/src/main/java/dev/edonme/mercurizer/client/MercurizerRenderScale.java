package dev.edonme.mercurizer.client;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.edonme.mercurizer.client.mesh.ShaderPacks;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.UniformType;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;
import java.util.Optional;

public final class MercurizerRenderScale {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mercurizer");

    static final float[] STEPS = {1.0f, 0.8f, 0.72f, 0.66f};
    private static final int STREAK = 3;

    private static final RenderPipeline UPSCALE = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("mercurizer", "pipeline/upscale"))
            .withVertexShader("core/screenquad")
            .withFragmentShader(Identifier.fromNamespaceAndPath("mercurizer", "core/upscale"))
            .withBindGroupLayout(BindGroupLayout.builder()
                    .withUniform("InSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                    .build())
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .build();

    private static final RenderPipeline SMOOTH = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("mercurizer", "pipeline/upscale_smooth"))
            .withVertexShader("core/screenquad")
            .withFragmentShader(Identifier.fromNamespaceAndPath("mercurizer", "core/upscale_smooth"))
            .withBindGroupLayout(BindGroupLayout.builder()
                    .withUniform("InSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                    .build())
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .build();

    enum Method { OWN, SMOOTH }
    static Method method = Method.OWN;

    private static final boolean BETTER_RESOLUTION = FabricLoader.getInstance().isModLoaded("betterresolution");

    private static TextureTarget target;
    private static boolean drawing;
    private static int step = 0;
    private static int downStreak, upStreak;
    private static double fpsBeforeDown;
    private static int stepBeforeDown;
    private static final int DEEP = STEPS.length - 1;
    private static int checkWindows, holdWindows;
    private static final int HOLD = 150;
    private static int failedTries;
    private static double fpsTried;
    private static int backWindows;
    private static int sinceUp = 150, upHold, upTries;
    private static int changes;
    private static boolean broken;
    private static double fpsBeforeSmooth;
    private static int smoothWindows, smoothHold, smoothTries;
    private static boolean smoothMeasured, smoothBroken;

    private MercurizerRenderScale() {
    }

    public static boolean enabled() {
        return testGoal > 0 || !Boolean.FALSE.equals(MercurizerConfig.get().renderScale);
    }

    private static boolean weakGraphics() {
        if (MercurizerMobile.isMobile()) return true;
        MercurizerCapabilities caps = MercurizerCapabilities.getCached();
        if (caps != null) return caps.isIntegratedGpu();
        MercurizerVulkanDeviceInfo vulkan = MercurizerVulkanProbe.getCached();
        if (vulkan != null) return vulkan.isIntegrated;
        return false;
    }

    private static double testGoal;

    static void setTestGoal(double fps) {
        testGoal = fps;
        step = 0;
        failedTries = 0;
        downStreak = upStreak = 0;
        checkWindows = holdWindows = 0;
        resetSmoothing();
    }

    static boolean testingSteps() {
        return testGoal > 0;
    }

    static String blockedBy() {
        if (broken) return "upscale shader failed";
        if (BETTER_RESOLUTION) return "Better Resolution is installed";
        if (ShaderPacks.active()) return "a shader pack is in use";
        return null;
    }

    public static float scale() {
        return STEPS[step];
    }

    public static int changes() {
        return changes;
    }

    private static boolean shouldScale() {
        if (forced != null) return true;
        return step > 0 && enabled() && blockedBy() == null && (testGoal > 0 || !MercurizerRuntimePolicy.isTestRunning());
    }

    private static Float forced;

    public static void force(Float value) {
        forced = value;
    }

    private static float activeScale() {
        return forced != null ? forced : scale();
    }

    public static RenderTarget redirect() {
        return drawing ? target : null;
    }

    static int[] scaledSize() {
        if (!shouldScale() || broken) return null;
        float s = activeScale();
        if (s >= 0.999f) return null;
        RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        return new int[] {Math.max(1, Math.round(main.width * s)), Math.max(1, Math.round(main.height * s))};
    }

    public static float lodScale() {
        if (!shouldScale() || broken) return 1f;
        return Math.min(1f, activeScale());
    }

    public static void beginWorld(RenderTarget main) {
        if (!shouldScale() || broken) return;
        float s = activeScale();
        if (s >= 0.999f) return;
        int w = Math.max(1, Math.round(main.width * s));
        int h = Math.max(1, Math.round(main.height * s));
        if (target == null) {
            target = new TextureTarget("Mercurizer world", w, h, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
        } else if (target.width != w || target.height != h) {
            target.resize(w, h);
        }
        drawing = true;
    }

    public static void endWorld(RenderTarget main) {
        if (!drawing) return;
        drawing = false;
        RenderPipeline pipeline = method == Method.SMOOTH ? SMOOTH : UPSCALE;
        try {
            RenderTarget image = MercurizerSmoothing.combine(target);
            try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    () -> "Mercurizer upscale", main.getColorTextureView(), Optional.empty())) {
                pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform("InSampler", image.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
                pass.draw(3, 1, 0, 0);
            }
        } catch (RuntimeException e) {
            if (method != Method.OWN) {
                LOGGER.warn("[Mercurizer] The {} upscale failed, using the own one", method, e);
                method = Method.OWN;
                smoothBroken = true;
                return;
            }
            broken = true;
            LOGGER.warn("[Mercurizer] Render scale turned off, the upscale failed", e);
        }
    }

    static void onWindow(MercurizerBottleneck.Kind kind, double fps, double gpuIdle) {
        if (!enabled() || blockedBy() != null || testGoal == 0 && MercurizerRuntimePolicy.isTestRunning()) {
            if (step != 0) setStep(0, "off");
            failedTries = 0;
            downStreak = upStreak = 0;
            checkWindows = holdWindows = backWindows = 0;
            upHold = upTries = 0;
            sinceUp = 150;
            if (forced == null) resetSmoothing();
            return;
        }
        double goal = ownGoal();
        boolean capped = kind == MercurizerBottleneck.Kind.VSYNC || kind == MercurizerBottleneck.Kind.LIMIT || kind == MercurizerBottleneck.Kind.CAPPED;
        double reachable = capped && gpuIdle > 0 ? fps / Math.max(0.05, 1 - gpuIdle) : fps;
        sinceUp++;
        if (upHold > 0) upHold--;
        if (checkWindows > 0 && --checkWindows == 0 && reachable < fpsBeforeDown * 1.03) {
            if (step < DEEP) {
                setStep(DEEP, String.format(Locale.ROOT, "small step brought nothing, %.0f FPS before and %.0f after", fpsBeforeDown, fps));
                checkWindows = STREAK;
                return;
            }
            setStep(stepBeforeDown, String.format(Locale.ROOT, "no gain, %.0f FPS before and %.0f after", fpsBeforeDown, fps));
            fpsTried = reachable;
            backWindows = STREAK;
            return;
        }
        if (checkWindows > 0) return;
        if (backWindows > 0) {
            if (--backWindows > 0) return;
            if (reachable * 1.08 < fpsTried && fps < goal * 0.95) {
                setStep(DEEP, String.format(Locale.ROOT, "worth it after all, %.0f FPS with it and %.0f without", fpsTried, reachable));
                return;
            }
            holdWindows = HOLD << Math.min(failedTries++, 3);
            return;
        }
        if (smoothWindows > 0) {
            if (--smoothWindows == 0) finishSmoothTry(fps, goal);
            return;
        }
        if (smoothHold > 0) smoothHold--;
        if (holdWindows > 0) holdWindows--;
        boolean gpu = kind == MercurizerBottleneck.Kind.GPU || kind == MercurizerBottleneck.Kind.BALANCED
                || kind == MercurizerBottleneck.Kind.CPU && gpuIdle < 0;
        boolean down = gpu && holdWindows == 0 && fps < goal * 0.95 && step < DEEP;
        double headroom = step > 0 ? Math.pow(STEPS[step - 1] / STEPS[step], 2) : 1;
        boolean up = step > 0 && upHold == 0 && reachable > goal * headroom * 1.1;
        downStreak = down ? downStreak + 1 : 0;
        upStreak = up ? upStreak + 1 : 0;
        if (downStreak >= STREAK) {
            fpsBeforeDown = fps;
            stepBeforeDown = step;
            if (sinceUp < 150) upHold = 40 << Math.min(upTries++, 3);
            else upTries = 0;
            setStep(step + 1, String.format(Locale.ROOT, "graphics card limit at %.0f FPS, goal %.0f", fps, goal));
            checkWindows = STREAK;
        } else if (upStreak >= STREAK) {
            sinceUp = 0;
            setStep(step - 1, String.format(Locale.ROOT, "headroom at %.0f FPS", fps));
        } else if (step > 0 && !down && !up) considerSmoothing(gpu, fps, goal);
    }

    private static void considerSmoothing(boolean gpu, double fps, double goal) {
        if (method == Method.OWN) {
            if (smoothBroken || smoothHold > 0) return;
            fpsBeforeSmooth = fps;
            method = Method.SMOOTH;
            smoothWindows = STREAK;
        } else if (gpu && !smoothMeasured && fps < goal * 0.95) {
            method = Method.OWN;
            smoothHold = STREAK;
        }
    }

    private static void finishSmoothTry(double fps, double goal) {
        boolean reachesGoal = fps >= goal * 0.95;
        boolean cheap = fpsBeforeSmooth < goal * 0.95 && fps >= fpsBeforeSmooth * 0.95;
        smoothMeasured = !reachesGoal;
        if (!reachesGoal && !cheap) {
            method = Method.OWN;
            smoothHold = HOLD << Math.min(smoothTries++, 3);
        }
        LOGGER.info("[Mercurizer] Smoothing {} ({} FPS before, {} with it)", method == Method.SMOOTH ? "on" : "off, too slow here",
                Math.round(fpsBeforeSmooth), Math.round(fps));
    }

    private static void resetSmoothing() {
        method = Method.OWN;
        smoothWindows = smoothHold = smoothTries = 0;
        smoothMeasured = false;
    }

    private static double ownGoal() {
        double goal = goalFps();
        if (testGoal > 0 || MercurizerConfig.get().renderScale != null || weakGraphics()) return goal;
        return Math.min(goal, 60);
    }

    static double goalFps() {
        if (testGoal > 0) return testGoal;
        Minecraft mc = Minecraft.getInstance();
        int refresh = 60;
        try {
            refresh = Math.round(mc.getWindow().getActiveVideoMode().getRefreshRate());
        } catch (RuntimeException ignored) {
        }
        if (refresh <= 0) refresh = 60;
        int limit = mc.options.framerateLimit().get();
        int heatCap = MercurizerHeatGuard.cap();
        if (heatCap > 0) limit = Math.min(limit, heatCap);
        return limit > 0 && limit < 260 ? Math.min(limit, refresh) : refresh;
    }

    private static void setStep(int next, String why) {
        step = next;
        downStreak = upStreak = 0;
        changes++;
        LOGGER.info("[Mercurizer] World resolution {}% ({})", Math.round(STEPS[step] * 100), why);
    }

    static String describe() {
        if (!enabled()) return "off";
        String blocked = blockedBy();
        if (blocked != null) return "paused, " + blocked;
        return Math.round(scale() * 100) + "%" + (step > 0 && method == Method.SMOOTH ? " smooth" : "") + ", " + changes + " changes";
    }
}
