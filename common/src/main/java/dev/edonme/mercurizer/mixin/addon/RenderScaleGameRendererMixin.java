package dev.edonme.mercurizer.mixin.addon;

import dev.edonme.mercurizer.client.MercurizerRenderScale;
import dev.edonme.mercurizer.client.MercurizerSmoothing;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class RenderScaleGameRendererMixin {
    @ModifyArg(method = "renderLevel", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;setProjectionMatrix(Lorg/joml/Matrix4f;Lcom/mojang/blaze3d/ProjectionType;)V", ordinal = 0), index = 0)
    private Matrix4f mercurizer$jitter(Matrix4f projection) {
        MercurizerSmoothing.jitter(projection, Minecraft.getInstance().gameRenderer.getMainCamera());
        return projection;
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V"))
    private void mercurizer$beforeWorld(CallbackInfo ci) {
        MercurizerRenderScale.beginWorld(Minecraft.getInstance().getMainRenderTarget());
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V", shift = At.Shift.AFTER))
    private void mercurizer$afterWorld(CallbackInfo ci) {
        MercurizerRenderScale.endWorld();
    }
}
