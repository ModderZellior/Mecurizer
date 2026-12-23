package dev.edonme.mercurizer.mixin.addon;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.edonme.mercurizer.client.MercurizerRenderScale;
import dev.edonme.mercurizer.client.MercurizerSmoothing;
import com.llamalad7.mixinextras.sugar.Local;
import org.joml.Matrix4f;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public class RenderScaleGameRendererMixin {
    @Shadow @Final private RenderTarget mainRenderTarget;

    @Inject(method = "mainRenderTarget", at = @At("HEAD"), cancellable = true)
    private void mercurizer$scaledTarget(CallbackInfoReturnable<RenderTarget> cir) {
        RenderTarget scaled = MercurizerRenderScale.redirect();
        if (scaled != null) cir.setReturnValue(scaled);
    }

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void mercurizer$jitter(CallbackInfo ci) {
        MercurizerSmoothing.jitter(((GameRenderer) (Object) this).gameRenderState().levelRenderState.cameraRenderState);
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"))
    private void mercurizer$captureProjection(CallbackInfo ci, @Local(ordinal = 0) Matrix4f projection) {
        MercurizerSmoothing.capture(projection);
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;render"))
    private void mercurizer$beforeWorld(CallbackInfo ci) {
        MercurizerRenderScale.beginWorld(this.mainRenderTarget);
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;render", shift = At.Shift.AFTER))
    private void mercurizer$afterWorld(CallbackInfo ci) {
        MercurizerSmoothing.unjitter(((GameRenderer) (Object) this).gameRenderState().levelRenderState.cameraRenderState);
        MercurizerRenderScale.endWorld(this.mainRenderTarget);
    }
}
