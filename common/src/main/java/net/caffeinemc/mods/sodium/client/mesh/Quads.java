package net.caffeinemc.mods.sodium.client.mesh;

import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import org.joml.Vector3fc;

/**
 * The only place that reads baked quad vertices, since their layout changes between Minecraft versions.
 */
final class Quads {
    private Quads() {
    }

    static Vector3fc position(BakedQuad quad, int vertex) {
        return quad.position(vertex);
    }

    static float u(BakedQuad quad, int vertex) {
        return UVPair.unpackU(quad.packedUV(vertex));
    }

    static float v(BakedQuad quad, int vertex) {
        return UVPair.unpackV(quad.packedUV(vertex));
    }

    static TextureAtlasSprite sprite(BakedQuad quad) {
        return quad.materialInfo().sprite();
    }

    static Direction direction(BakedQuad quad) {
        return quad.direction();
    }

    static int tint(BakedQuad quad) {
        return quad.materialInfo().tintIndex();
    }

    // 26.3 replaced the shade flag with the direction a quad is shaded as; equal values shade alike
    static Direction shade(BakedQuad quad) {
        return quad.materialInfo().shadeDirectionOverride();
    }

    static int emission(BakedQuad quad) {
        return quad.materialInfo().lightEmission();
    }
}
