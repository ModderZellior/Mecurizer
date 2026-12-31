package dev.edonme.mercurizer.mixin.addon;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.device.GpuSurface;
import dev.edonme.mercurizer.client.MercurizerBottleneck;
import dev.edonme.mercurizer.client.MercurizerMemoryTip;
import dev.edonme.mercurizer.client.MercurizerMobile;
import dev.edonme.mercurizer.client.MercurizerStutterAnalyzer;
import dev.edonme.mercurizer.client.MercurizerTrial;
import dev.edonme.mercurizer.client.mesh.MercurizerShaderGuard;
import net.minecraft.client.Minecraft;
import net.minecraft.network.PacketProcessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MercurizerMinecraftMixin {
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
    }

    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;submit()V"))
    private void markFrameEnd(boolean advanceGameTime, CallbackInfo ci) {
        MercurizerBottleneck.endFrameGpu();
    }

    @WrapOperation(method = "renderFrame", at = @At(value = "INVOKE",
            target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V"))
    private void timeSwap(GpuSurface surface, Operation<Void> original) {
        long start = System.nanoTime();
        original.call(surface);
        MercurizerBottleneck.recordSwap(System.nanoTime() - start);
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
