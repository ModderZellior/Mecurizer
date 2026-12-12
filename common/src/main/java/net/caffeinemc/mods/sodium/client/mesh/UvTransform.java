package net.caffeinemc.mods.sodium.client.mesh;

public final class UvTransform {
    private static final float EPS = 1e-3f;

    private UvTransform() {
    }

    public static float[] standard(int face, float x, float y, float z) {
        return switch (face) {
            case Faces.DOWN -> new float[]{x, 1 - z};
            case Faces.UP -> new float[]{x, z};
            case Faces.NORTH -> new float[]{1 - x, 1 - y};
            case Faces.SOUTH -> new float[]{x, 1 - y};
            case Faces.WEST -> new float[]{z, 1 - y};
            default -> new float[]{1 - z, 1 - y};
        };
    }

    public static float[] apply(int t, float u, float v) {
        for (int i = 0; i < (t & 3); i++) {
            float tmp = u;
            u = 1 - v;
            v = tmp;
        }
        if (t >= 4)
            u = 1 - u;
        return new float[]{u, v};
    }

    public static int detect(int face, float[] pos, float[] uv) {
        outer:
        for (int t = 0; t < 8; t++) {
            for (int i = 0; i < 4; i++) {
                float[] s = standard(face, pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2]);
                float[] r = apply(t, s[0], s[1]);
                if (Math.abs(r[0] - uv[i * 2]) > EPS || Math.abs(r[1] - uv[i * 2 + 1]) > EPS)
                    continue outer;
            }
            return t;
        }
        return -1;
    }
}
