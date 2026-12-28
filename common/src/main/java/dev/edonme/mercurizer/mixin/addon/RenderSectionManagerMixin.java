package dev.edonme.mercurizer.mixin.addon;

import dev.edonme.mercurizer.client.MercurizerBenchmarkController;
import dev.edonme.mercurizer.client.MercurizerFrameTracker;
import dev.edonme.mercurizer.client.MercurizerRuntimePolicy;
import dev.edonme.mercurizer.client.MercurizerStutterAnalyzer;
import dev.edonme.mercurizer.client.MercurizerTuning;
import dev.edonme.mercurizer.client.mesh.MercurizerMeshing;
import dev.edonme.mercurizer.client.mesh.CubeModels;
import dev.edonme.mercurizer.client.mesh.MergeStats;
import dev.edonme.mercurizer.client.mesh.SectionMerger;
import dev.edonme.mercurizer.client.mesh.MeshingDial;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderSectionManager.class)
public class RenderSectionManagerMixin {
    @Shadow private long lastFrameDuration;
    @Unique
    private long updateStart;
    @Unique
    private long uploadStart;


    @Inject(method = "destroy", at = @At("RETURN"))
    private void forgetSections(CallbackInfo ci) {
        CubeModels.clear();
        MergeStats.clear();
        SectionMerger.forgetAll();
        MercurizerMeshing.forgetPending();
    }

    @Inject(method = "onSectionRemoved", at = @At("RETURN"))
    private void forgetSection(int x, int y, int z, CallbackInfo ci) {
        MercurizerMeshing.forgetSection(x, y, z);
    }

    @Inject(method = "updateChunks", at = @At("HEAD"))
    private void recordFrameTime(CallbackInfo ci) {
        this.updateStart = System.nanoTime();
        MercurizerFrameTracker.record(this.lastFrameDuration);
        MercurizerBenchmarkController.loadStored();
        if (MercurizerMeshing.updateCamera()) {
            MercurizerMeshing.collectRebuilds();
        }
        MercurizerMeshing.collectLeaves();
        MeshingDial.sample();
        this.rebuildCloseFastSections();
    }

    @Unique
    private void rebuildCloseFastSections() {
        RenderSectionManager self = (RenderSectionManager) (Object) this;
        long pos;
        while ((pos = MercurizerMeshing.nextRebuild()) != MercurizerMeshing.NO_SECTION) {
            self.scheduleRebuild(SectionPos.x(pos), SectionPos.y(pos), SectionPos.z(pos), false);
        }
    }

    @Inject(method = "updateChunks", at = @At("RETURN"))
    private void recordUpdateTime(CallbackInfo ci) {
        MercurizerStutterAnalyzer.addChunkTime(System.nanoTime() - this.updateStart);
    }

    @Inject(method = "processChunkBuilds", at = @At("HEAD"))
    private void startUpload(CallbackInfo ci) {
        this.uploadStart = System.nanoTime();
    }

    @Inject(method = "processChunkBuilds", at = @At("RETURN"))
    private void recordUploadTime(CallbackInfo ci) {
        MercurizerStutterAnalyzer.addChunkTime(System.nanoTime() - this.uploadStart);
    }

    @Inject(method = "tickVisibleRenders", at = @At("HEAD"), cancellable = true)
    private void limitTextureAnimation(CallbackInfo ci) {
        if (!MercurizerRuntimePolicy.shouldAnimateVisibleTexturesThisFrame(this.lastFrameDuration)) {
            ci.cancel();
        }
    }

    @ModifyConstant(method = "updateChunks", constant = @Constant(floatValue = 0.3f, ordinal = 0))
    private float modifyUploadFraction(float original) {
        return MercurizerTuning.getUploadFraction();
    }

    @ModifyConstant(method = "updateChunks", constant = @Constant(longValue = 10_000_000L, ordinal = 0))
    private long modifyMinUploadBudget(long original) {
        return MercurizerTuning.getMinUploadBudgetNs();
    }
}
