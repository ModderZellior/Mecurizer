package dev.edonme.mercurizer.mixin.addon;

import dev.edonme.mercurizer.client.MercurizerBenchmarkController;
import dev.edonme.mercurizer.client.MercurizerCullPace;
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
import net.caffeinemc.mods.sodium.client.render.chunk.async.CullTask;
import net.caffeinemc.mods.sodium.client.render.chunk.occlusion.CullType;
import net.caffeinemc.mods.sodium.client.render.chunk.occlusion.SectionTree;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

@Mixin(RenderSectionManager.class)
public class RenderSectionManagerMixin {
    @Shadow private long lastFrameDuration;
    @Shadow private boolean needsGraphUpdate;
    @Shadow private CullTask pendingTask;
    @Shadow @Final private Map<CullType, SectionTree> cullResults;
    @Unique private long merc$lastCullNs;
    @Unique private long merc$lastCullSection = Long.MIN_VALUE;
    @Unique private long merc$uploadStartNs = -1;
    @Unique private long merc$scheduleNs;


    @Inject(method = "scheduleAsyncWork", at = @At("HEAD"), cancellable = true)
    private void skipRepeatedCull(Viewport viewport, FogParameters fog, boolean occlusion, CallbackInfo ci) {
        if (this.pendingTask != null) return;
        long now = System.nanoTime();
        long section = viewport.getChunkCoord().asLong();
        if (MercurizerCullPace.enabled() && !this.needsGraphUpdate && section == merc$lastCullSection
                && this.cullResults.containsKey(CullType.REGULAR) && MercurizerCullPace.tooSoon(merc$lastCullNs, now)) {
            ci.cancel();
            return;
        }
        merc$lastCullNs = now;
        merc$lastCullSection = section;
    }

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
        MercurizerFrameTracker.onFrameStart();
        MercurizerBenchmarkController.loadStored();
        if (MercurizerMeshing.updateCamera()) {
            MercurizerMeshing.collectRebuilds();
        }
        MercurizerMeshing.collectLeaves();
        MeshingDial.sample();
        this.rebuildCloseFastSections();
        merc$uploadStartNs = System.nanoTime();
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
    private void recordSchedule(CallbackInfo ci) {
        merc$scheduleNs = System.nanoTime() - merc$uploadStartNs;
    }

    @Inject(method = "processChunkBuilds", at = @At("HEAD"))
    private void startUpload(CallbackInfo ci) {
        merc$uploadStartNs = System.nanoTime();
    }

    @Inject(method = "processChunkBuilds", at = @At("RETURN"))
    private void recordUploadComplete(CallbackInfo ci) {
        if (merc$uploadStartNs > 0) {
            long uploadNs = System.nanoTime() - merc$uploadStartNs + merc$scheduleNs;
            merc$scheduleNs = 0;
            long targetNs = this.lastFrameDuration > 0 ? this.lastFrameDuration : 16_666_666L;
            MercurizerFrameTracker.onUploadComplete(uploadNs, targetNs);
            MercurizerStutterAnalyzer.addChunkTime(uploadNs);
        }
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
