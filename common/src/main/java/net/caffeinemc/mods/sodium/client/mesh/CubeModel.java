package net.caffeinemc.mods.sodium.client.mesh;

import net.minecraft.client.renderer.block.model.BakedQuad;

public record CubeModel(boolean solid, BakedQuad[][] faces, boolean[] varies, int[] transform,
        int[] log2W, int[] log2H, boolean[] mergeable) {
}
