package net.caffeinemc.mods.sodium.mixin.addon;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.TracyFrameCapture;
import com.mojang.blaze3d.platform.Window;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import net.caffeinemc.mods.sodium.client.MercurizerBottleneck;
import net.caffeinemc.mods.sodium.client.MercurizerMobile;
import net.caffeinemc.mods.sodium.client.MercurizerRuntimePolicy;
import net.caffeinemc.mods.sodium.client.MercurizerStutterAnalyzer;
import net.caffeinemc.mods.sodium.client.MercurizerTestHooks;
import net.caffeinemc.mods.sodium.client.MercurizerTestRecorder;
import net.caffeinemc.mods.sodium.client.SodiumClientMod;
import net.minecraft.client.Minecraft;
import net.minecraft.util.profiling.Profiler;
import net.minecraft.util.profiling.ProfilerFiller;
import org.lwjgl.opengl.GL32C;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MercurizerMinecraftMixin {
    @Unique
    private final LongArrayFIFOQueue fences = new LongArrayFIFOQueue();

    @Unique
    private long lastFrameStart = 0;

    @Inject(method = "runTick", at = @At("HEAD"))
    private void preRender(boolean tick, CallbackInfo ci) {
        long now = System.nanoTime();
        if (this.lastFrameStart != 0) {
            long frameNs = now - this.lastFrameStart;
            MercurizerStutterAnalyzer.onFrameFinished(frameNs);
            MercurizerBottleneck.onFrameFinished(frameNs);
            MercurizerTestRecorder.onFrameFinished(frameNs);
            MercurizerTestHooks.onFrame(frameNs);
            MercurizerMobile.onFrame(Minecraft.getInstance());
        }
        this.lastFrameStart = now;
        MercurizerStutterAnalyzer.beginFrame();
        MercurizerBottleneck.beginFrameGpu();

        if (!MercurizerRuntimePolicy.preferSafeStagingPath()) {
            return;
        }

        ProfilerFiller profiler = Profiler.get();
        profiler.push("wait_for_gpu");

        while (this.fences.size() > MercurizerRuntimePolicy.getEffectiveCpuRenderAheadLimit(SodiumClientMod.options().advanced.cpuRenderAheadLimit)) {
            var fence = this.fences.dequeueLong();
            GL32C.glClientWaitSync(fence, GL32C.GL_SYNC_FLUSH_COMMANDS_BIT, Long.MAX_VALUE);
            GL32C.glDeleteSync(fence);
        }

        profiler.pop();
    }

    @WrapOperation(method = "runTick", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/Window;updateDisplay(Lcom/mojang/blaze3d/TracyFrameCapture;)V"))
    private void timeSwap(Window window, TracyFrameCapture capture, Operation<Void> original) {
        MercurizerBottleneck.endFrameGpu();
        long start = System.nanoTime();
        original.call(window, capture);
        MercurizerBottleneck.recordSwap(System.nanoTime() - start);
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void tickTestTools(CallbackInfo ci) {
        MercurizerTestHooks.onTick();
    }

    @Inject(method = "runTick", at = @At("RETURN"))
    private void postRender(boolean tick, CallbackInfo ci) {
        if (!MercurizerRuntimePolicy.preferSafeStagingPath()) {
            return;
        }

        var fence = GL32C.glFenceSync(GL32C.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);

        if (fence == 0) {
            throw new RuntimeException("Failed to create fence object");
        }

        this.fences.enqueue(fence);
    }
}
