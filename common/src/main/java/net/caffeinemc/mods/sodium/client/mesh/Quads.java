package net.caffeinemc.mods.sodium.client.mesh;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The only place that reads baked quad vertices, since their layout changes between Minecraft versions.
 * Here they are still packed ints in the block vertex format: position, color, uv, light, normal.
 */
final class Quads {
    private static final int STRIDE = 8;

    private Quads() {
    }

    static Vector3fc position(BakedQuad quad, int vertex) {
        int[] data = quad.vertices();
        int o = vertex * STRIDE;
        return new Vector3f(Float.intBitsToFloat(data[o]), Float.intBitsToFloat(data[o + 1]), Float.intBitsToFloat(data[o + 2]));
    }

    static float u(BakedQuad quad, int vertex) {
        return Float.intBitsToFloat(quad.vertices()[vertex * STRIDE + 4]);
    }

    static float v(BakedQuad quad, int vertex) {
        return Float.intBitsToFloat(quad.vertices()[vertex * STRIDE + 5]);
    }

    static TextureAtlasSprite sprite(BakedQuad quad) {
        return quad.sprite();
    }

    static Direction direction(BakedQuad quad) {
        return quad.direction();
    }

    static int tint(BakedQuad quad) {
        return quad.tintIndex();
    }

    static boolean shade(BakedQuad quad) {
        return quad.shade();
    }

    static int emission(BakedQuad quad) {
        return quad.lightEmission();
    }
}