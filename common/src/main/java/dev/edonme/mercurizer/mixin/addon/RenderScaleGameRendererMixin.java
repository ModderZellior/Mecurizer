package dev.edonme.mercurizer.mixin.addon;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import dev.edonme.mercurizer.client.MercurizerRenderScale;
import dev.edonme.mercurizer.client.MercurizerSmoothing;
import com.llamalad7.mixinextras.sugar.Local;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public abstract class RenderScaleGameRendererMixin {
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

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"))
    private void mercurizer$captureProjection(CallbackInfo ci, @Local(ordinal = 0) Matrix4f projection) {
        MercurizerSmoothing.capture(projection);
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Lorg/joml/Vector4f;ZZ)V"))
    private void mercurizer$drawWorldScaled(LevelRenderer renderer, GraphicsResourceAllocator allocator, boolean fancy,
                                            CameraRenderState camera,
                                            GpuBufferSlice fog, Vector4f fogColor, boolean flag, boolean flag2,
                                            Operation<Void> original) {
        MercurizerRenderScale.beginWorld(this.mainRenderTarget);
        try {
            original.call(renderer, allocator, fancy, camera, fog, fogColor, flag, flag2);
        } finally {
            MercurizerSmoothing.unjitter(camera);
            MercurizerRenderScale.endWorld(this.mainRenderTarget);
        }
    }
}
