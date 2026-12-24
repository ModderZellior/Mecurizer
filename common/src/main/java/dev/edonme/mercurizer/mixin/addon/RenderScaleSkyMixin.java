package dev.edonme.mercurizer.mixin.addon;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.edonme.mercurizer.client.MercurizerRenderScale;
import net.minecraft.client.renderer.SkyRenderer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SkyRenderer.class)
public abstract class RenderScaleSkyMixin {
    // the sky keeps the target it got at startup
    @ModifyExpressionValue(method = "*", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/SkyRenderer;renderTarget:Lcom/mojang/blaze3d/pipeline/RenderTarget;", opcode = Opcodes.GETFIELD))
    private RenderTarget mercurizer$scaledSky(RenderTarget original) {
        RenderTarget scaled = MercurizerRenderScale.redirect();
        return scaled != null ? scaled : original;
    }
}
