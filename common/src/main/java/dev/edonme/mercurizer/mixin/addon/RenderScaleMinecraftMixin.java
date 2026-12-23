package dev.edonme.mercurizer.mixin.addon;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.edonme.mercurizer.client.MercurizerRenderScale;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public class RenderScaleMinecraftMixin {
    @Inject(method = "getMainRenderTarget", at = @At("HEAD"), cancellable = true)
    private void mercurizer$scaledTarget(CallbackInfoReturnable<RenderTarget> cir) {
        RenderTarget scaled = MercurizerRenderScale.redirect();
        if (scaled != null) cir.setReturnValue(scaled);
    }
}
