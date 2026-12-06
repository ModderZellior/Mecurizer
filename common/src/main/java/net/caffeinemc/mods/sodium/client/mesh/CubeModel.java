package net.caffeinemc.mods.sodium.client.mesh;

import net.minecraft.client.resources.model.geometry.BakedQuad;

/**
 * A block whose model is six full faces, some possibly layered. Arrays are indexed by face.
 * faces holds one sampled variant; varies marks faces that change with the block's random seed.
 * A face that isn't mergeable is still drawn, just one block at a time.
 */
public record CubeModel(boolean solid, BakedQuad[][] faces, boolean[] varies, int[] transform,
        int[] log2W, int[] log2H, boolean[] mergeable) {
}
