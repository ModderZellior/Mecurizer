package dev.edonme.mercurizer.mixin.addon;

import dev.edonme.mercurizer.client.mesh.CubeModels;
import dev.edonme.mercurizer.client.mesh.MercurizerMeshing;
import dev.edonme.mercurizer.client.mesh.MergeStats;
import dev.edonme.mercurizer.client.mesh.SectionMerger;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public class LevelRendererMixin {
    @Inject(method = "invalidateCompiledGeometry", at = @At("HEAD"))
    private void resetMergeCaches(CallbackInfo ci) {
        CubeModels.clear();
        MergeStats.clear();
        SectionMerger.forgetAll();
        MercurizerMeshing.forgetPending();
    }
}
