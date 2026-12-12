package dev.edonme.mercurizer.mixin.addon;

import net.caffeinemc.mods.sodium.client.gl.shader.ShaderLoader;
import dev.edonme.mercurizer.client.mesh.MergeShaderPatch;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ShaderLoader.class, remap = false)
public class MergeShaderLoaderMixin {
    @Inject(method = "getShaderSource", at = @At("RETURN"), cancellable = true)
    private static void mercurizer$patchSource(ResourceLocation name, CallbackInfoReturnable<String> cir) {
        cir.setReturnValue(MergeShaderPatch.patch(name.getPath(), cir.getReturnValue()));
    }
}
