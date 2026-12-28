package dev.edonme.mercurizer.mixin.addon;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import dev.edonme.mercurizer.client.MercurizerRenderScale;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderTarget.class)
public class RenderScaleTargetMixin {
    @Inject(method = "bindWrite", at = @At("RETURN"))
    private void mercurizer$matchViewport(boolean setViewport, CallbackInfo ci) {
        RenderTarget self = (RenderTarget) (Object) this;
        if (!setViewport && MercurizerRenderScale.needsViewport(self)) {
            GlStateManager._viewport(0, 0, self.width, self.height);
        }
    }
}
