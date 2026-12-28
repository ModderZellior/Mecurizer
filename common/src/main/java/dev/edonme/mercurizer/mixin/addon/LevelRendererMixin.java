package dev.edonme.mercurizer.mixin.addon;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.edonme.mercurizer.client.MercurizerRenderScale;
import dev.edonme.mercurizer.client.MercurizerStutterAnalyzer;
import dev.edonme.mercurizer.client.mesh.CubeModels;
import dev.edonme.mercurizer.client.mesh.MercurizerMeshing;
import dev.edonme.mercurizer.client.mesh.MergeStats;
import dev.edonme.mercurizer.client.mesh.SectionMerger;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public class LevelRendererMixin {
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
    private int timeLightUpdates(LevelLightEngine engine, Operation<Integer> original) {
        long start = System.nanoTime();
        int result = original.call(engine);
        MercurizerStutterAnalyzer.addLightTime(System.nanoTime() - start);
        return result;
    }

    @ModifyArg(method = "renderLevel", index = 1, require = 0, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/renderer/PostChain;addToFrame(Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;IILnet/minecraft/client/renderer/PostChain$TargetBundle;Ljava/util/function/Consumer;)V"))
    private int fullWidth(int size) {
        return MercurizerRenderScale.outlineWidth(size);
    }

    @ModifyArg(method = "renderLevel", index = 2, require = 0, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/renderer/PostChain;addToFrame(Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;IILnet/minecraft/client/renderer/PostChain$TargetBundle;Ljava/util/function/Consumer;)V"))
    private int fullHeight(int size) {
        return MercurizerRenderScale.outlineHeight(size);
    }
}
