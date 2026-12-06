package net.caffeinemc.mods.sodium.mixin.addon;

import net.caffeinemc.mods.sodium.client.MercurizerFrameTracker;
import net.caffeinemc.mods.sodium.client.MercurizerRuntimePolicy;
import net.caffeinemc.mods.sodium.client.MercurizerStutterAnalyzer;
import net.caffeinemc.mods.sodium.client.MercurizerTuning;
import net.caffeinemc.mods.sodium.client.mesh.MercurizerMeshing;
import net.caffeinemc.mods.sodium.client.mesh.MeshingDial;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.executor.ChunkBuilder;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.minecraft.client.Minecraft;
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

@Mixin(RenderSectionManager.class)
public class RenderSectionManagerMixin {
    @Shadow private long lastFrameDuration;
    @Shadow @Final private ChunkBuilder builder;
    @Unique private long merc$uploadStartNs = -1;

    @Inject(method = "updateChunks", at = @At("HEAD"))
    private void recordFrameTime(CallbackInfo ci) {
        MercurizerFrameTracker.onFrameStart();
        MercurizerTuning.checkRefinement(Minecraft.getInstance().gameDirectory);
        if (MercurizerMeshing.updateCamera()) {
            MercurizerMeshing.collectRebuilds();
        }
        MercurizerMeshing.updateBacklog(this.builder.getBusyThreadCount(), this.builder.getTotalThreadCount(), this.builder.isBuildQueueEmpty());
        MercurizerMeshing.collectDeferred();
        MeshingDial.sample();
        this.rebuildCloseFastSections();
        merc$uploadStartNs = System.nanoTime();
    }

    // fast merging is only meant for far away terrain, so sections the camera came close to are built again,
    // a few per frame so crossing into a new chunk doesn't queue hundreds at once
    @Unique
    private void rebuildCloseFastSections() {
        RenderSectionManager self = (RenderSectionManager) (Object) this;
        long pos;
        while ((pos = MercurizerMeshing.nextRebuild()) != MercurizerMeshing.NO_SECTION) {
            self.scheduleRebuild(SectionPos.x(pos), SectionPos.y(pos), SectionPos.z(pos), false);
        }
    }

    @Inject(method = "updateChunks", at = @At("RETURN"))
    private void recordUploadComplete(CallbackInfo ci) {
        if (merc$uploadStartNs > 0) {
            long uploadNs = System.nanoTime() - merc$uploadStartNs;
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
        if (MercurizerRuntimePolicy.usesSodium(MercurizerRuntimePolicy.SODIUM_UPLOAD_SHARE)) return original;
        return MercurizerTuning.getUploadFraction();
    }

    @ModifyConstant(method = "updateChunks", constant = @Constant(longValue = 10_000_000L, ordinal = 0))
    private long modifyMinUploadBudget(long original) {
        if (MercurizerRuntimePolicy.usesSodium(MercurizerRuntimePolicy.SODIUM_MIN_BUDGET)) return original;
        return MercurizerTuning.getMinUploadBudgetNs();
    }
}
