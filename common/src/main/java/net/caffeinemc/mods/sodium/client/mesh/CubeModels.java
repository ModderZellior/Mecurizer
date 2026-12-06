package net.caffeinemc.mods.sodium.client.mesh;

import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3fc;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class CubeModels {
    private static final Direction[] DIRECTIONS = Direction.values();
    // enough to catch the random rotations vanilla gives stone, sand, dirt and friends
    private static final int VARIANT_SAMPLES = 16;

    // for modpacks and other mods: blocks in this tag are always drawn the normal way
    public static final TagKey<Block> NO_GREEDY = Models.blockTag("mercurizer", "no_greedy");

    private static final Map<BlockState, Optional<CubeModel>> CACHE = new ConcurrentHashMap<>();

    private CubeModels() {
    }

    public static CubeModel get(BlockState state) {
        Optional<CubeModel> cached = CACHE.get(state);
        if (cached == null) {
            cached = Optional.ofNullable(build(state));
            CACHE.put(state, cached);
        }
        return cached.orElse(null);
    }

    public static void clear() {
        CACHE.clear();
    }

    private static CubeModel build(BlockState state) {
        if (state.is(NO_GREEDY))
            return null;
        if (state.getRenderShape() != RenderShape.MODEL || state.hasBlockEntity() || !state.getFluidState().isEmpty())
            return null;
        // Translucent faces get depth sorted per quad, so stretching them would break the sort. Cutout is
        // fine: leaves, glass and grass overlays just discard pixels.
        Models.Layer layer = Models.layer(state);
        if (layer == Models.Layer.OTHER)
            return null;

        BakedQuad[][] faces = cubeFaces(Models.sample(state, 0));
        if (faces == null)
            return null;

        boolean[] varies = new boolean[6];
        for (int i = 1; i < VARIANT_SAMPLES; i++) {
            BakedQuad[][] other = cubeFaces(Models.sample(state, i));
            if (other == null)
                return null;
            for (int f = 0; f < 6; f++) {
                if (!sameLook(faces[f], other[f]))
                    varies[f] = true;
            }
        }

        int[] transform = new int[6];
        int[] log2W = new int[6];
        int[] log2H = new int[6];
        boolean[] mergeable = new boolean[6];
        for (int f = 0; f < 6; f++) {
            // layered faces, like grass sides with their overlay, are drawn one block at a time
            if (faces[f].length != 1)
                continue;
            BakedQuad q = faces[f][0];
            TextureAtlasSprite sprite = Quads.sprite(q);
            log2W[f] = log2(sprite.contents().width());
            log2H[f] = log2(sprite.contents().height());
            transform[f] = UvTransform.detect(f, positions(q), spriteUvs(q));
            mergeable[f] = transform[f] >= 0 && log2W[f] >= 0 && log2H[f] >= 0;
        }
        return new CubeModel(layer == Models.Layer.SOLID, faces, varies, transform, log2W, log2H, mergeable);
    }

    private static BakedQuad[][] cubeFaces(Models.Sample part) {
        if (part == null || !part.quads(null).isEmpty())
            return null;
        BakedQuad[][] faces = new BakedQuad[6][];
        for (Direction dir : DIRECTIONS) {
            List<BakedQuad> list = part.quads(dir);
            if (list.isEmpty())
                return null;
            for (BakedQuad q : list) {
                if (!isFullFace(q, dir))
                    return null;
            }
            faces[dir.ordinal()] = list.toArray(new BakedQuad[0]);
        }
        return faces;
    }

    private static boolean isFullFace(BakedQuad q, Direction dir) {
        if (Quads.direction(q) != dir || Quads.emission(q) != 0)
            return false;
        int axis = dir.getAxis().ordinal();
        float plane = dir.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
        float minA = 1, maxA = 0, minB = 1, maxB = 0;
        for (int i = 0; i < 4; i++) {
            Vector3fc p = Quads.position(q, i);
            float[] c = {p.x(), p.y(), p.z()};
            if (c[axis] != plane)
                return false;
            float a = c[(axis + 1) % 3], b = c[(axis + 2) % 3];
            if ((a != 0 && a != 1) || (b != 0 && b != 1))
                return false;
            minA = Math.min(minA, a);
            maxA = Math.max(maxA, a);
            minB = Math.min(minB, b);
            maxB = Math.max(maxB, b);
        }
        return minA == 0 && maxA == 1 && minB == 0 && maxB == 1;
    }

    private static boolean sameLook(BakedQuad[] a, BakedQuad[] b) {
        if (a.length != b.length)
            return false;
        for (int i = 0; i < a.length; i++) {
            if (!sameLook(a[i], b[i]))
                return false;
        }
        return true;
    }

    private static boolean sameLook(BakedQuad a, BakedQuad b) {
        if (Quads.sprite(a) != Quads.sprite(b) || Quads.tint(a) != Quads.tint(b) || Quads.shade(a) != Quads.shade(b))
            return false;
        for (int i = 0; i < 4; i++) {
            if (!Quads.position(a, i).equals(Quads.position(b, i)) || Quads.u(a, i) != Quads.u(b, i) || Quads.v(a, i) != Quads.v(b, i))
                return false;
        }
        return true;
    }

    private static float[] positions(BakedQuad q) {
        float[] out = new float[12];
        for (int i = 0; i < 4; i++) {
            Vector3fc p = Quads.position(q, i);
            out[i * 3] = p.x();
            out[i * 3 + 1] = p.y();
            out[i * 3 + 2] = p.z();
        }
        return out;
    }

    private static float[] spriteUvs(BakedQuad q) {
        TextureAtlasSprite s = Quads.sprite(q);
        float du = s.getU1() - s.getU0();
        float dv = s.getV1() - s.getV0();
        float[] out = new float[8];
        for (int i = 0; i < 4; i++) {
            out[i * 2] = (Quads.u(q, i) - s.getU0()) / du;
            out[i * 2 + 1] = (Quads.v(q, i) - s.getV0()) / dv;
        }
        return out;
    }

    // -1 unless n is a power of two the shader can express (1..128)
    private static int log2(int n) {
        if (n <= 0 || n > 128 || Integer.bitCount(n) != 1)
            return -1;
        return Integer.numberOfTrailingZeros(n);
    }
}
