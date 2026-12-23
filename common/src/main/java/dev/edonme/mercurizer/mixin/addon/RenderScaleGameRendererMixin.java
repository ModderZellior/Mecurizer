package dev.edonme.mercurizer.mixin.addon;

import dev.edonme.mercurizer.client.MercurizerRenderScale;
import dev.edonme.mercurizer.client.MercurizerSmoothing;
import com.llamalad7.mixinextras.sugar.Local;
import org.joml.Matrix4f;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class RenderScaleGameRendererMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void mercurizer$jitter(CallbackInfo ci) {
        MercurizerSmoothing.jitter(((GameRenderer) (Object) this).getGameRenderState().levelRenderState.cameraRenderState);
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"))
    private void mercurizer$captureProjection(CallbackInfo ci, @Local(ordinal = 0) Matrix4f projection) {
        MercurizerSmoothing.capture(projection);
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel"))
    private void mercurizer$beforeWorld(CallbackInfo ci) {
        MercurizerRenderScale.beginWorld(Minecraft.getInstance().getMainRenderTarget());
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel", shift = At.Shift.AFTER))
    private void mercurizer$afterWorld(CallbackInfo ci) {
        MercurizerSmoothing.unjitter(((GameRenderer) (Object) this).getGameRenderState().levelRenderState.cameraRenderState);
        MercurizerRenderScale.endWorld();
    }
}
