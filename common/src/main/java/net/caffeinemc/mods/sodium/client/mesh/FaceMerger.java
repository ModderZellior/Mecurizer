package net.caffeinemc.mods.sodium.client.mesh;

import net.minecraft.client.resources.model.geometry.BakedQuad;
import org.joml.Vector3fc;

import java.util.Arrays;

/**
 * Collects mergeable faces of one section and turns them into rectangles. Shared by the vanilla and
 * Sodium paths, which only differ in how they record faces and write vertices. One instance per thread.
 *
 * Every face keeps its four corner colours, lights and shades (in the order of the block's own quad). In exact
 * mode those are all equal anyway; in fast mode a merged quad takes each corner from the block sitting in
 * that corner of the rectangle, so shading is smoothed across it instead of copied from one block.
 */
final class FaceMerger {
    interface Sink {
        void quad(Appearance look, float[] corners, int[] colors, int[] lights, int[] shades);
    }

    private final int[][] ids = new int[6][4096];
    private final int[] cornerColor = new int[6 * 4096 * 4];
    private final int[] cornerLight = new int[6 * 4096 * 4];
    private final int[] cornerShade = new int[6 * 4096 * 4];
    // looks of this section by id, plus an open hash table over them, all reused between sections
    private Appearance[] looks = new Appearance[64];
    private BakedQuad[] shapes = new BakedQuad[64];
    private int lookCount;
    private Appearance[] table = new Appearance[128];
    private int[] tableIds = new int[128];
    private final GreedyMesher mesher = new GreedyMesher();
    private final float[] corners = new float[12];
    private final int[] colors = new int[4], lights = new int[4], shades = new int[4];
    // count() keeps its rectangles here so mesh() doesn't have to run the mesher a second time
    private final int[] rects = new int[6 * 4096 * 7];
    private int rectCount;
    private boolean counted;
    // neighbouring faces mostly look the same, so the last look of each side skips the map
    private final Appearance[] lastLook = new Appearance[6];
    private final int[] lastId = new int[6];
    private boolean empty = true;

    void reset() {
        if (empty)
            return;
        for (int[] faceIds : ids)
            Arrays.fill(faceIds, 0);
        Arrays.fill(looks, 0, lookCount, null);
        Arrays.fill(shapes, 0, lookCount, null);
        Arrays.fill(table, null);
        lookCount = 0;
        Arrays.fill(lastLook, null);
        counted = false;
        empty = true;
    }

    /**
     * @param shape the block's own quad for this face, its corner order is reused for the merged quad
     */
    void add(int index, Appearance look, BakedQuad shape, int[] color, int[] light, int[] shade) {
        int face = look.face();
        int id;
        if (lastLook[face] == look) {
            id = lastId[face];
        } else {
            id = idOf(look, shape);
            lastLook[face] = look;
            lastId[face] = id;
        }
        ids[face][index] = id;
        counted = false;
        int slot = (look.face() * 4096 + index) * 4;
        System.arraycopy(color, 0, cornerColor, slot, 4);
        System.arraycopy(light, 0, cornerLight, slot, 4);
        System.arraycopy(shade, 0, cornerShade, slot, 4);
        empty = false;
    }

    private int idOf(Appearance look, BakedQuad shape) {
        int mask = table.length - 1;
        int i = look.hashCode() & mask;
        for (Appearance at; (at = table[i]) != null; i = (i + 1) & mask) {
            if (at == look || at.equals(look))
                return tableIds[i];
        }
        if (lookCount == looks.length) {
            looks = Arrays.copyOf(looks, lookCount * 2);
            shapes = Arrays.copyOf(shapes, lookCount * 2);
        }
        looks[lookCount] = look;
        shapes[lookCount] = shape;
        int id = ++lookCount;
        table[i] = look;
        tableIds[i] = id;
        // keep the table at most half full so probing stays short
        if (lookCount * 2 > table.length)
            grow();
        return id;
    }

    private void grow() {
        table = new Appearance[table.length * 2];
        tableIds = new int[table.length];
        int mask = table.length - 1;
        for (int id = 1; id <= lookCount; id++) {
            int i = looks[id - 1].hashCode() & mask;
            while (table[i] != null)
                i = (i + 1) & mask;
            table[i] = looks[id - 1];
            tableIds[i] = id;
        }
    }

    /**
     * @return how many quads merging would write, without writing them
     */
    int count() {
        if (empty)
            return 0;
        rectCount = 0;
        mesher.mesh(ids, this::record);
        counted = true;
        return rectCount;
    }

    private void record(int face, int layer, int u, int v, int w, int h, int id) {
        int o = rectCount++ * 7;
        rects[o] = face;
        rects[o + 1] = layer;
        rects[o + 2] = u;
        rects[o + 3] = v;
        rects[o + 4] = w;
        rects[o + 5] = h;
        rects[o + 6] = id;
    }

    /**
     * @return how many quads were written
     */
    int mesh(Sink sink) {
        if (empty)
            return 0;
        if (!counted)
            count();
        for (int r = 0; r < rectCount; r++) {
            int at = r * 7;
            int face = rects[at], layer = rects[at + 1], u = rects[at + 2], v = rects[at + 3], w = rects[at + 4], h = rects[at + 5], id = rects[at + 6];
            BakedQuad shape = shapes[id - 1];
            for (int i = 0; i < 4; i++) {
                Vector3fc c = Quads.position(shape, i);
                float a, b;
                int o = i * 3;
                switch (face) {
                    case Faces.DOWN, Faces.UP -> {
                        a = c.x();
                        b = c.z();
                        corners[o] = u + a * w;
                        corners[o + 1] = layer + c.y();
                        corners[o + 2] = v + b * h;
                    }
                    case Faces.NORTH, Faces.SOUTH -> {
                        a = c.x();
                        b = c.y();
                        corners[o] = u + a * w;
                        corners[o + 1] = v + b * h;
                        corners[o + 2] = layer + c.z();
                    }
                    default -> {
                        a = c.z();
                        b = c.y();
                        corners[o] = layer + c.x();
                        corners[o + 1] = v + b * h;
                        corners[o + 2] = u + a * w;
                    }
                }
                // the block in this corner of the rectangle lends its own value for the same corner
                int block = Faces.blockIndex(face, layer, a > 0 ? u + w - 1 : u, b > 0 ? v + h - 1 : v);
                int slot = (face * 4096 + block) * 4 + i;
                colors[i] = cornerColor[slot];
                lights[i] = cornerLight[slot];
                shades[i] = cornerShade[slot];
            }
            sink.quad(looks[id - 1], corners, colors, lights, shades);
        }
        return rectCount;
    }
}
