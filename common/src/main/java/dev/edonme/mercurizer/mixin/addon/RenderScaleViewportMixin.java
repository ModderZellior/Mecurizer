package dev.edonme.mercurizer.mixin.addon;

import com.mojang.blaze3d.platform.GlStateManager;
import dev.edonme.mercurizer.client.MercurizerRenderScale;
import org.lwjgl.opengl.GL30;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GlStateManager.class)
public class RenderScaleViewportMixin {
    @Inject(method = "_glBindFramebuffer", at = @At("HEAD"))
    private static void mercurizer$trackFramebuffer(int target, int framebuffer, CallbackInfo ci) {
        if (target == GL30.GL_FRAMEBUFFER || target == GL30.GL_DRAW_FRAMEBUFFER) MercurizerRenderScale.onBind(framebuffer);
    }

    @Inject(method = "_viewport", at = @At("HEAD"), cancellable = true)
    private static void mercurizer$scaledViewport(int x, int y, int width, int height, CallbackInfo ci) {
        int[] scaled = MercurizerRenderScale.viewport(x, y, width, height);
        if (scaled != null) {
            ci.cancel();
            GlStateManager._viewport(scaled[0], scaled[1], scaled[2], scaled[3]);
        }
    }
}
