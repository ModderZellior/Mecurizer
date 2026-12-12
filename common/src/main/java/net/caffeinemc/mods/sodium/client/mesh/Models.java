package net.caffeinemc.mods.sodium.client.mesh;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

final class Models {
    enum Layer { SOLID, CUTOUT, OTHER }

    private static final Direction[] DIRECTIONS = Direction.values();

    private Models() {
    }

    static Vec3 cameraPosition(Minecraft mc) {
        return mc.gameRenderer.getMainCamera().position();
    }

    static TagKey<Block> blockTag(String namespace, String path) {
        return TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(namespace, path));
    }

    static Layer layer(BlockState state) {
        Sample part = sample(state, 0);
        if (part == null)
            return Layer.OTHER;
        Layer result = null;
        for (Direction dir : DIRECTIONS) {
            for (BakedQuad q : part.quads(dir)) {
                ChunkSectionLayer layer = q.materialInfo().layer();
                Layer l = layer == ChunkSectionLayer.SOLID ? Layer.SOLID : layer == ChunkSectionLayer.CUTOUT ? Layer.CUTOUT : Layer.OTHER;
                if (l == Layer.OTHER)
                    return Layer.OTHER;
                if (result == null || l == Layer.CUTOUT)
                    result = l;
            }
        }
        return result != null ? result : Layer.OTHER;
    }

    static Sample sample(BlockState state, int sample) {
        List<BlockStateModelPart> parts = new ArrayList<>();
        Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(state)
                .collectParts(RandomSource.create(state.getSeed(new BlockPos(sample * 37, 64, sample * 101))), parts);
        return parts.size() == 1 ? parts.getFirst()::getQuads : null;
    }

    interface Sample {
        List<BakedQuad> quads(Direction direction);
    }
}
