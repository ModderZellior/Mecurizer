package dev.edonme.mercurizer.mixin.addon;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.TracyFrameCapture;
import com.mojang.blaze3d.platform.Window;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import dev.edonme.mercurizer.client.MercurizerBottleneck;
import dev.edonme.mercurizer.client.mesh.MercurizerShaderGuard;
import dev.edonme.mercurizer.client.MercurizerMobile;
import dev.edonme.mercurizer.client.MercurizerRuntimePolicy;
import dev.edonme.mercurizer.client.MercurizerMemoryTip;
import dev.edonme.mercurizer.client.MercurizerStutterAnalyzer;
import dev.edonme.mercurizer.client.MercurizerTrial;
import net.caffeinemc.mods.sodium.client.SodiumClientMod;
import net.minecraft.client.Minecraft;
import net.minecraft.network.PacketProcessor;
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
        MercurizerShaderGuard.beforeFrame();
        long now = System.nanoTime();
        if (this.lastFrameStart != 0) {
            long frameNs = now - this.lastFrameStart;
            MercurizerStutterAnalyzer.onFrameFinished(frameNs);
            MercurizerBottleneck.onFrameFinished(frameNs);
            MercurizerMemoryTip.onFrame();
            MercurizerTrial.onFrame(frameNs);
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

    @WrapOperation(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;runAllTasks()V"))
    private void timeTasks(Minecraft minecraft, Operation<Void> original) {
        long start = System.nanoTime();
        original.call(minecraft);
        MercurizerStutterAnalyzer.addPacketTime(System.nanoTime() - start);
    }

    @WrapOperation(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;tick()V"))
    private void timeTick(Minecraft minecraft, Operation<Void> original) {
        long start = System.nanoTime();
        original.call(minecraft);
        MercurizerStutterAnalyzer.addTickTime(System.nanoTime() - start);
    }

    @WrapOperation(method = "runTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/PacketProcessor;processQueuedPackets()V"))
    private void timePackets(PacketProcessor processor, Operation<Void> original) {
        long start = System.nanoTime();
        original.call(processor);
        MercurizerStutterAnalyzer.addPacketTime(System.nanoTime() - start);
    }
}
