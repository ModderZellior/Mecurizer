package net.caffeinemc.mods.sodium.mixin.addon;

import com.llamalad7.mixinextras.injector.WrapWithCondition;
import net.caffeinemc.mods.sodium.client.mesh.SectionMerger;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.builder.ChunkMeshBufferBuilder;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// runs for every block and quad of every section, so nothing here may allocate
@Mixin(value = BlockRenderer.class, remap = false)
public class MergeBlockRendererMixin {
    @Inject(method = "renderModel", at = @At("HEAD"))
    private void mercurizer$startBlock(BlockStateModel model, BlockState state, BlockPos pos, BlockPos local, CallbackInfo ci) {
        SectionMerger.get().startBlock(state, local);
    }

    @Inject(method = "renderModel", at = @At("RETURN"))
    private void mercurizer$endBlock(BlockStateModel model, BlockState state, BlockPos pos, BlockPos local, CallbackInfo ci) {
        SectionMerger.get().endBlock();
    }

    @WrapWithCondition(method = "bufferQuad", at = @At(value = "INVOKE",
            target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/vertex/builder/ChunkMeshBufferBuilder;push([Lnet/caffeinemc/mods/sodium/client/render/chunk/vertex/format/ChunkVertexEncoder$Vertex;I)V"))
    private boolean mercurizer$offerQuad(ChunkMeshBufferBuilder builder, ChunkVertexEncoder.Vertex[] vertices, int material) {
        return !SectionMerger.get().offer(builder, vertices, material);
    }
}
