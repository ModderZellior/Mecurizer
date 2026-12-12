package net.caffeinemc.mods.sodium.client.mesh;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;

record Appearance(Object target, TextureAtlasSprite sprite, int face, int transform, int log2W, int log2H,
        int color, int light, int shade, int material) {
}
