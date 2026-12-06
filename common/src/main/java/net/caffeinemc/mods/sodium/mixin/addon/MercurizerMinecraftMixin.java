package net.caffeinemc.mods.sodium.mixin.addon;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.TracyFrameCapture;
import net.caffeinemc.mods.sodium.client.MercurizerBottleneck;
import net.caffeinemc.mods.sodium.client.MercurizerMobile;
import net.caffeinemc.mods.sodium.client.MercurizerStutterAnalyzer;
import net.caffeinemc.mods.sodium.client.MercurizerTestHooks;
import net.caffeinemc.mods.sodium.client.MercurizerTestRecorder;
import net.minecraft.client.Minecraft;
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
    }

    @WrapOperation(method = "renderFrame", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;flipFrame(Lcom/mojang/blaze3d/TracyFrameCapture;)V"))
    private void timeSwap(TracyFrameCapture capture, Operation<Void> original) {
        MercurizerBottleneck.endFrameGpu();
        long start = System.nanoTime();
        original.call(capture);
        MercurizerBottleneck.recordSwap(System.nanoTime() - start);
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void tickTestTools(CallbackInfo ci) {
        MercurizerTestHooks.onTick();
    }
}
