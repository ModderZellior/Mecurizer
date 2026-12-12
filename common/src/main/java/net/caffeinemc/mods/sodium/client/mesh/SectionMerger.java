package net.caffeinemc.mods.sodium.client.mesh;

import net.caffeinemc.mods.sodium.client.MercurizerMobile;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.builder.ChunkMeshBufferBuilder;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.impl.CompactChunkVertex;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The Sodium path. Sodium renders every block itself; while it renders a plain cube, the quads it pushes
 * are offered here first. Evenly lit faces are kept back and merged at the end of the section, the rest go
 * through untouched. Sodium's vertex format has no spare normal, so the shader info rides in unused
 * material bits instead (see MergeShaderPatch). One instance per chunk builder thread.
 */
public final class SectionMerger {
    private static final ThreadLocal<SectionMerger> INSTANCE = ThreadLocal.withInitial(SectionMerger::new);

    // Sodium uses the low three material bits, the shader reads ours from bit 3 up
    private static final int MATERIAL_SHIFT = 3;

    private final FaceMerger merger = new FaceMerger();
    // in fast sections the exact result is built alongside, only to see whether fast changed anything at all
    private final FaceMerger exactMerger = new FaceMerger();
    private boolean fastDiffers;
    private long fastHash, exactHash;
    private final ChunkVertexEncoder.Vertex[] quad = ChunkVertexEncoder.Vertex.uninitializedQuad();
    private final float[] xs = new float[4], ys = new float[4], zs = new float[4], us = new float[4], vs = new float[4];
    private final int[] order = new int[4], colors = new int[4], lights = new int[4], shades = new int[4];

    // sections that were last built with fast merging, so they can be rebuilt exactly once the camera gets close
    private static final Set<Long> FAST_SECTIONS = ConcurrentHashMap.newKeySet();

    private boolean active;
    private boolean fastMode;
    private long section;
    private CubeModel model;
    private int index, bx, by, bz;
    private int faces, copied;
    private long startNs;
    private int distance;

    // the faces kept back for merging, as Sodium handed them over, in case merging this section doesn't pay
    private int kept;
    private float[] keptFloats = new float[256 * 4 * 6];
    private int[] keptInts = new int[256 * 4 * 2];
    private int[] keptMaterials = new int[256];
    private ChunkMeshBufferBuilder[] keptTargets = new ChunkMeshBufferBuilder[256];

    public static SectionMerger get() {
        return INSTANCE.get();
    }

    public static Set<Long> fastSections() {
        return FAST_SECTIONS;
    }

    public static void forgetAll() {
        FAST_SECTIONS.clear();
    }

    public void begin(SectionPos sectionPos) {
        merger.reset();
        exactMerger.reset();
        fastDiffers = false;
        model = null;
        faces = 0;
        copied = 0;
        section = sectionPos.asLong();
        startNs = System.nanoTime();
        kept = 0;
        distance = MercurizerMeshing.distanceTo(sectionPos.x(), sectionPos.z());
        MercurizerMeshing.Mode mode = MercurizerMeshing.modeFor(sectionPos);
        active = mode != MercurizerMeshing.Mode.OFF && MergeShaderPatch.patched() && !ShaderPacks.active();
        if (active && MercurizerMeshing.shouldDefer(section)) {
            active = false;
        } else if (active) {
            MercurizerMeshing.merged(section);
        }
        fastMode = active && mode == MercurizerMeshing.Mode.FAST;
        if (fastMode) {
            FAST_SECTIONS.add(section);
        } else {
            FAST_SECTIONS.remove(section);
        }
    }

    /**
     * @param local block position inside the section
     */
    public void startBlock(BlockState state, BlockPos local) {
        model = active ? CubeModels.get(state) : null;
        if (model == null)
            return;
        bx = local.getX();
        by = local.getY();
        bz = local.getZ();
        index = Faces.index(bx, by, bz);
    }

    public void endBlock() {
        model = null;
    }

    /**
     * @return true if the quad was kept for merging, false if Sodium should write it as usual
     */
    public boolean offer(ChunkMeshBufferBuilder target, ChunkVertexEncoder.Vertex[] vertices, int material) {
        if (model == null)
            return false;
        faces++;
        for (int i = 0; i < 4; i++) {
            ChunkVertexEncoder.Vertex v = vertices[i];
            xs[i] = v.x;
            ys[i] = v.y;
            zs[i] = v.z;
            us[i] = v.u;
            vs[i] = v.v;
        }
        int face = FaceCheck.faceOf(xs, ys, zs, bx, by, bz);
        int size = face >= 0 ? sizeCode(face) : -1;
        BakedQuad shape = face >= 0 ? model.faces()[face][0] : null;
        // blending shade across see-through blocks lights up the faces inside them, so cutout always merges exactly
        boolean fast = fastMode && model.solid();
        int step = 1;
        if (size < 0 || !model.mergeable()[face] || !(fast || flat(vertices, step)) || !FaceCheck.matchesModel(us, vs, model, face)
                || !FaceCheck.cornerOrder(shape, xs, ys, zs, bx, by, bz, order)) {
            copied++;
            return false;
        }

        for (int c = 0; c < 4; c++) {
            ChunkVertexEncoder.Vertex v = vertices[order[c]];
            colors[c] = v.color;
            lights[c] = v.light;
            shades[c] = Float.floatToIntBits(v.ao);
        }
        int code = 1 + size * 8 + model.transform()[face];
        Appearance look = look(0, target, Quads.sprite(shape), face, model.transform()[face], model.log2W()[face], model.log2H()[face],
                fast ? 0 : Shade.color(colors[0], step), fast ? 0 : Shade.light(lights[0], step),
                fast ? 0 : Shade.ao(Float.intBitsToFloat(shades[0]), step), material | (code << MATERIAL_SHIFT));
        merger.add(index, look, shape, colors, lights, shades);
        keep(target, vertices, material);
        if (fastMode) {
            if (fast && !flat(vertices, 1)) {
                // exact merging would have left this unevenly lit face alone
                fastDiffers = true;
            } else {
                Appearance exactLook = fast ? look(1, target, Quads.sprite(shape), face, model.transform()[face], model.log2W()[face], model.log2H()[face],
                        Shade.color(colors[0], 1), Shade.light(lights[0], 1), Shade.ao(Float.intBitsToFloat(shades[0]), 1),
                        material | (code << MATERIAL_SHIFT)) : look;
                exactMerger.add(index, exactLook, shape, colors, lights, shades);
            }
        }
        return true;
    }

    // the last look per merger and side, handed out again while the next face looks the same
    private final Appearance[] recent = new Appearance[12];

    private Appearance look(int merger, Object target, TextureAtlasSprite sprite, int face, int transform, int log2W, int log2H,
            int color, int light, int shade, int material) {
        int slot = merger * 6 + face;
        Appearance last = recent[slot];
        if (last != null && last.target() == target && last.sprite() == sprite && last.transform() == transform
                && last.log2W() == log2W && last.log2H() == log2H && last.color() == color && last.light() == light
                && last.shade() == shade && last.material() == material) {
            return last;
        }
        Appearance look = new Appearance(target, sprite, face, transform, log2W, log2H, color, light, shade, material);
        recent[slot] = look;
        return look;
    }

    public void finish() {
        if (faces == 0) {
            FAST_SECTIONS.remove(section);
        }
        fastHash = 0;
        long meshStart = System.nanoTime();
        boolean merging = kept == 0 || pays(merger.count());
        int merged = merging ? merger.mesh(this::write) : writeKept();
        // a fast section that came out exactly like exact merging would never need rebuilding up close
        if (!merging) {
            FAST_SECTIONS.remove(section);
        } else if (fastMode && !fastDiffers && FAST_SECTIONS.contains(section)) {
            exactHash = 0;
            int exactQuads = exactMerger.mesh((look, corners, c, l, s) -> exactHash += quadHash(look, corners, c, l, s));
            if (exactQuads == merged && exactHash == fastHash) {
                FAST_SECTIONS.remove(section);
            }
        }
        exactMerger.reset();
        if (active) {
            long end = System.nanoTime();
            MeshingDial.recordSection(merging, end - startNs, end - meshStart, faces, copied + merged);
        }
        if (faces > 0)
            MergeStats.record(section, faces, copied + merged, CompactChunkVertex.STRIDE);
        else
            MergeStats.forget(section);
        merger.reset();
    }

    // Whether the vertices merging saves are worth more GPU time than the merged pixels cost at this distance.
    // Also leaves a note where that changes, so the section gets built again once the camera crosses it.
    private boolean pays(int mergedQuads) {
        if (MercurizerMobile.isMobile() || !MeshingDial.hasProbe() || MercurizerMeshing.isMergeAll()) return true;
        double payoff = MeshingDial.payoffDistance(kept - mergedQuads, kept, faces);
        boolean pays = distance >= payoff;
        MercurizerMeshing.notePayoff(section, pays, payoff);
        return pays;
    }

    private void keep(ChunkMeshBufferBuilder target, ChunkVertexEncoder.Vertex[] vertices, int material) {
        if (kept == keptTargets.length) {
            int size = kept * 2;
            keptFloats = Arrays.copyOf(keptFloats, size * 4 * 6);
            keptInts = Arrays.copyOf(keptInts, size * 4 * 2);
            keptMaterials = Arrays.copyOf(keptMaterials, size);
            keptTargets = Arrays.copyOf(keptTargets, size);
        }
        for (int i = 0; i < 4; i++) {
            ChunkVertexEncoder.Vertex v = vertices[i];
            int f = (kept * 4 + i) * 6;
            keptFloats[f] = v.x;
            keptFloats[f + 1] = v.y;
            keptFloats[f + 2] = v.z;
            keptFloats[f + 3] = v.ao;
            keptFloats[f + 4] = v.u;
            keptFloats[f + 5] = v.v;
            int n = (kept * 4 + i) * 2;
            keptInts[n] = v.color;
            keptInts[n + 1] = v.light;
        }
        keptMaterials[kept] = material;
        keptTargets[kept] = target;
        kept++;
    }

    // hands the kept faces to Sodium unchanged, exactly what it would have written itself
    private int writeKept() {
        for (int q = 0; q < kept; q++) {
            for (int i = 0; i < 4; i++) {
                ChunkVertexEncoder.Vertex v = quad[i];
                int f = (q * 4 + i) * 6;
                v.x = keptFloats[f];
                v.y = keptFloats[f + 1];
                v.z = keptFloats[f + 2];
                v.ao = keptFloats[f + 3];
                v.u = keptFloats[f + 4];
                v.v = keptFloats[f + 5];
                int n = (q * 4 + i) * 2;
                v.color = keptInts[n];
                v.light = keptInts[n + 1];
            }
            keptTargets[q].push(quad, keptMaterials[q]);
            keptTargets[q] = null;
        }
        return kept;
    }

    private void write(Appearance look, float[] corners, int[] colors, int[] lights, int[] shades) {
        if (fastMode) fastHash += quadHash(look, corners, colors, lights, shades);
        TextureAtlasSprite sprite = look.sprite();
        float cu = (sprite.getU0() + sprite.getU1()) * 0.5f;
        float cv = (sprite.getV0() + sprite.getV1()) * 0.5f;
        // set field by field, Sodium 0.6 has no helper for it
        for (int i = 0; i < 4; i++) {
            ChunkVertexEncoder.Vertex v = quad[i];
            v.x = corners[i * 3];
            v.y = corners[i * 3 + 1];
            v.z = corners[i * 3 + 2];
            v.color = colors[i];
            v.ao = Float.intBitsToFloat(shades[i]);
            v.u = cu;
            v.v = cv;
            v.light = lights[i];
        }
        ((ChunkMeshBufferBuilder) look.target()).push(quad, look.material());
    }

    // summed per quad, so the order the quads come out in doesn't matter
    private static long quadHash(Appearance look, float[] corners, int[] colors, int[] lights, int[] shades) {
        long h = look.face();
        for (float c : corners) h = h * 31 + Float.floatToIntBits(c);
        for (int i = 0; i < 4; i++) {
            h = h * 31 + colors[i];
            h = h * 31 + lights[i];
            h = h * 31 + shades[i];
        }
        h *= 0x9E3779B97F4A7C15L;
        return h ^ (h >>> 29);
    }

    // the shader knows 16, 32 and 64 pixel square sprites; anything else stays one block per quad
    private int sizeCode(int face) {
        int w = model.log2W()[face], h = model.log2H()[face];
        return w == h && w >= 4 && w <= 6 ? w - 4 : -1;
    }

    private static boolean flat(ChunkVertexEncoder.Vertex[] q, int step) {
        ChunkVertexEncoder.Vertex a = q[0];
        for (int i = 1; i < 4; i++) {
            ChunkVertexEncoder.Vertex b = q[i];
            if (Shade.color(b.color, step) != Shade.color(a.color, step) || Shade.light(b.light, step) != Shade.light(a.light, step)
                    || (step <= 1 ? Float.floatToIntBits(b.ao) != Float.floatToIntBits(a.ao) : Shade.ao(b.ao, step) != Shade.ao(a.ao, step)))
                return false;
        }
        return true;
    }
}
