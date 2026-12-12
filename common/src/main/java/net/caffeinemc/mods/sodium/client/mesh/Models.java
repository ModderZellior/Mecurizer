package net.caffeinemc.mods.sodium.client.mesh;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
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
        return mc.gameRenderer.getMainCamera().getPosition();
    }

    static TagKey<Block> blockTag(String namespace, String path) {
        return TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(namespace, path));
    }

    static Layer layer(BlockState state) {
        RenderType layer = ItemBlockRenderTypes.getChunkRenderType(state);
        if (layer == RenderType.solid()) return Layer.SOLID;
        // 1.21.11 folds cutout_mipped into cutout; treated the same here so grass and leaves merge on every version
        if (layer == RenderType.cutout() || layer == RenderType.cutoutMipped()) return Layer.CUTOUT;
        return Layer.OTHER;
    }

    /**
     * The quads of one random variant of the model. Direction null means the quads that are never culled.
     * Weighted models pick their variant from the random source, so every direction gets the same seed.
     */
    static Sample sample(BlockState state, int sample) {
        BakedModel model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        // the seed has to come from a real position: java.util.Random gives almost the same first value for small seeds
        long seed = state.getSeed(new BlockPos(sample * 37, 64, sample * 101));
        return direction -> model.getQuads(state, direction, RandomSource.create(seed));
    }

    interface Sample {
        List<BakedQuad> quads(Direction direction);
    }
}
