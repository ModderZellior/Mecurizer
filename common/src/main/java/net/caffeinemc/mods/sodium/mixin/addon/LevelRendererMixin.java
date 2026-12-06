package net.caffeinemc.mods.sodium.mixin.addon;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.caffeinemc.mods.sodium.client.MercurizerStutterAnalyzer;
import net.caffeinemc.mods.sodium.client.mesh.CubeModels;
import net.caffeinemc.mods.sodium.client.mesh.MercurizerMeshing;
import net.caffeinemc.mods.sodium.client.mesh.MergeStats;
import net.caffeinemc.mods.sodium.client.mesh.SectionMerger;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public class LevelRendererMixin {
    // runs after resource reloads and graphics changes, the only times baked models can change
    @Inject(method = "allChanged", at = @At("HEAD"))
    private void resetMergeCaches(CallbackInfo ci) {
        CubeModels.clear();
        MergeStats.clear();
        SectionMerger.forgetAll();
        MercurizerMeshing.forgetPending();
    }

    @WrapOperation(
            method = "renderLevel",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/lighting/LevelLightEngine;runLightUpdates()I"))
    // timed so the stutter analysis can tell light spikes apart
    private int timeLightUpdates(LevelLightEngine engine, Operation<Integer> original) {
        long start = System.nanoTime();
        int result = original.call(engine);
        MercurizerStutterAnalyzer.addLightTime(System.nanoTime() - start);
        return result;
    }
}
