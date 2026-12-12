package net.caffeinemc.mods.sodium.client.mesh;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * The only place that asks Minecraft for block models, since that API changes between versions.
 */
final class Models {
    enum Layer { SOLID, CUTOUT, OTHER }

    private Models() {
    }

    static Vec3 cameraPosition(Minecraft mc) {
        return mc.gameRenderer.getMainCamera().position();
    }

    static TagKey<Block> blockTag(String namespace, String path) {
        return TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(namespace, path));
    }

    static Layer layer(BlockState state) {
        ChunkSectionLayer layer = ItemBlockRenderTypes.getChunkRenderType(state);
        if (layer == ChunkSectionLayer.SOLID) return Layer.SOLID;
        // 1.21.11 folds cutout_mipped into cutout; treated the same here so grass and leaves merge on every version
        if (layer == ChunkSectionLayer.CUTOUT || layer == ChunkSectionLayer.CUTOUT_MIPPED) return Layer.CUTOUT;
        return Layer.OTHER;
    }

    /**
     * The quads of one random variant of the model, null when the model is made of several parts.
     * Direction null means the quads that are never culled.
     */
    static Sample sample(BlockState state, int sample) {
        // the seed has to come from a real position: java.util.Random gives almost the same first value for small seeds
        List<BlockModelPart> parts = Minecraft.getInstance().getBlockRenderer().getBlockModel(state)
                .collectParts(RandomSource.create(state.getSeed(new BlockPos(sample * 37, 64, sample * 101))));
        return parts.size() == 1 ? parts.getFirst()::getQuads : null;
    }

    interface Sample {
        List<BakedQuad> quads(Direction direction);
    }
}
