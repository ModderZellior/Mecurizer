package net.caffeinemc.mods.sodium.client.mesh;

import net.caffeinemc.mods.sodium.client.MercurizerMobile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


/**
 * Patches Sodium's terrain shader source as Sodium loads it, so merged quads repeat their texture once per block.
 * If Sodium's shader ever changes so that an anchor below is missing, nothing is patched and face merging stays off
 * under Sodium instead of drawing stretched textures.
 */
public final class MergeShaderPatch {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mercurizer");

    private static final String VERTEX = "blocks/block_layer_opaque.vsh";
    private static final String FRAGMENT = "blocks/block_layer_opaque.fsh";

    private static volatile boolean vertexDone, fragmentDone;

    private MergeShaderPatch() {
    }

    public static boolean patched() {
        return vertexDone && fragmentDone;
    }

    public static String patch(String path, String source) {
        if ((path.endsWith(VERTEX) || path.endsWith(FRAGMENT)) && !MercurizerMobile.allowShaderPatch()) return source;
        if (path.endsWith(VERTEX)) {
            String out = vertex(source);
            vertexDone = out != null;
            return out != null ? out : source;
        }
        if (path.endsWith(FRAGMENT)) {
            String out = fragment(source);
            fragmentDone = out != null;
            return out != null ? out : source;
        }
        return source;
    }

    private static String vertex(String src) {
        String decl = "flat out uint v_Material;";
        String assign = "v_Material = _material_params;";
        // Sodium 0.6 and the 0.9 builds for Minecraft 26.2 and newer unpack the material in the vertex shader and
        // pass no material on, so add the varying the other versions have
        String positionLine = "vec3 position = _vert_position + translation;";
        if (!src.contains(positionLine)) {
            // 0.9.4 moves the position by the camera's offset inside the block
            positionLine = "vec3 position = (_vert_position + translation) - u_CameraOffset;";
        }
        if (!src.contains(decl) && src.contains("out vec2 v_TexCoord;") && src.contains(positionLine)) {
            // after the position line, since the merge varyings below read it
            src = src.replace("out vec2 v_TexCoord;", "out vec2 v_TexCoord;\n" + location(src, 0) + decl)
                    .replace(positionLine, positionLine + "\n    " + assign);
        }
        if (!src.contains(decl) || !src.contains(assign) || !src.contains("vec3 position = ")) {
            LOGGER.warn("[Mercurizer] Sodium's terrain vertex shader looks different than expected, face merging stays off");
            return null;
        }
        return src
                .replace(decl, decl + "\n\n"
                        + location(src, 1) + "out vec3 v_MergeLocal;\n"
                        + location(src, 2) + "out vec3 v_MergeView;\n"
                        + location(src, 3) + "flat out vec2 v_MergeUv;\n")
                .replace(assign, assign + """

                            v_MergeLocal = _vert_position;
                            v_MergeView = position;
                            v_MergeUv = _vert_tex_diffuse_coord;
                        """);
    }

    private static String fragment(String src) {
        String decl = "flat in uint v_Material;";
        String main = "void main() {";
        // Sodium 0.8 and newer sample through sampleNearest with a texel size uniform, 0.7 and 0.6 still use texture()
        boolean modern = src.contains(MODERN_SAMPLE);
        boolean legacy = !modern && src.contains(LEGACY_SAMPLE);
        if ((legacy || modern) && !src.contains(decl) && src.contains("in vec2 v_TexCoord;")) {
            src = src.replace("in vec2 v_TexCoord;", "in vec2 v_TexCoord;\n" + location(src, 0) + decl);
        }
        String sample = modern ? MODERN_SAMPLE : legacy ? LEGACY_SAMPLE : CLASSIC_SAMPLE;
        if (!src.contains(decl) || !src.contains(main) || !src.contains(sample)) {
            LOGGER.warn("[Mercurizer] Sodium's terrain fragment shader looks different than expected, face merging stays off");
            return null;
        }
        String target = sample.substring(0, sample.indexOf('=') + 1);
        String vanillaSample = sample.substring(target.length() + 1, sample.length() - 1);
        return src
                .replace(decl, decl + "\n\n"
                        + location(src, 1) + "in vec3 v_MergeLocal;\n"
                        + location(src, 2) + "in vec3 v_MergeView;\n"
                        + location(src, 3) + "flat in vec2 v_MergeUv;\n")
                .replace(main, (modern ? FUNCTIONS : FUNCTIONS.replace(MODERN_LOOKUP, legacy ? CLASSIC_LOOKUP.replace(MIPS_CLASSIC, MIPS_LEGACY) : CLASSIC_LOOKUP)
                        .replace("u_TexelSize", "mergeTexelSize()")) + main)
                .replace(sample, "uint mergeCode = (v_Material >> 3u) & 31u;\n    " + target + " mergeCode != 0u ? mergeSample(mergeCode) : "
                        + vanillaSample + ";");
    }

    // Shaders that give their varyings fixed locations (needed for Vulkan) get ours placed after Sodium's own four.
    // Both stages count the same way, so vertex and fragment side end up on matching locations.
    private static String location(String src, int index) {
        return src.contains("layout(location = ") ? "layout(location = " + (FIRST_FREE_LOCATION + index) + ") " : "";
    }

    private static final int FIRST_FREE_LOCATION = 4;

    // Mirrors the vanilla terrain.fsh in this mod. Sodium has no free per-vertex normal, so the face comes from
    // the triangle's own plane (screen space derivatives of its position) and which side the camera is on.
    private static final String MODERN_SAMPLE = "vec4 color = u_UseRGSS ? sampleRGSS(u_BlockTex, v_TexCoord, u_TexelSize) : sampleNearest(u_BlockTex, v_TexCoord, u_TexelSize);";
    private static final String CLASSIC_SAMPLE = "vec4 color = texture(u_BlockTex, v_TexCoord, lodBias);";
    private static final String LEGACY_SAMPLE = "vec4 diffuseColor = texture(u_BlockTex, v_TexCoord, v_MaterialMipBias);";
    private static final String MIPS_CLASSIC = "!_material_use_mips(v_Material)";
    // 0.6 only hands the fragment shader the bias, which is negative for blocks without mipmaps
    private static final String MIPS_LEGACY = "v_MaterialMipBias < 0.0";
    private static final String MODERN_LOOKUP = "return sampleNearest(u_BlockTex, clamp(uv, lo, hi), u_TexelSize, dx, dy, sqrt(dx * dx + dy * dy));";
    // without mipmaps the gradients are zeroed so the lookup stays on the full size texture, like Sodium's negative bias
    private static final String CLASSIC_LOOKUP = """
            if (!_material_use_mips(v_Material)) {
                    dx = vec2(0.0);
                    dy = vec2(0.0);
                }
                return textureGrad(u_BlockTex, clamp(uv, lo, hi), dx, dy);""";

    private static final String FUNCTIONS = """
            vec2 mergeTexelSize() {
                return 1.0 / vec2(textureSize(u_BlockTex, 0));
            }

            vec2 mergeStandardUv(int face, vec3 p) {
                vec3 f = fract(p);
                if (face == 0) return vec2(f.x, 1.0 - f.z);
                if (face == 1) return f.xz;
                if (face == 2) return vec2(1.0 - f.x, 1.0 - f.y);
                if (face == 3) return vec2(f.x, 1.0 - f.y);
                if (face == 4) return vec2(f.z, 1.0 - f.y);
                return vec2(1.0 - f.z, 1.0 - f.y);
            }

            vec2 mergePlane(int face, vec3 p) {
                if (face <= 1) return p.xz;
                if (face <= 3) return p.xy;
                return p.zy;
            }

            vec2 mergeTransform(int t, vec2 uv) {
                for (int i = 0; i < (t & 3); i++) {
                    uv = vec2(1.0 - uv.y, uv.x);
                }
                if (t >= 4) {
                    uv.x = 1.0 - uv.x;
                }
                return uv;
            }

            int mergeFace() {
                vec3 n = abs(cross(dFdx(v_MergeLocal), dFdy(v_MergeLocal)));
                // a face is only ever seen from outside, so the camera's side of the plane gives the direction
                if (n.y >= n.x && n.y >= n.z) return v_MergeView.y < 0.0 ? 1 : 0;
                if (n.z >= n.x) return v_MergeView.z < 0.0 ? 3 : 2;
                return v_MergeView.x < 0.0 ? 5 : 4;
            }

            vec4 mergeSample(uint code) {
                int t = int((code - 1u) & 7u);
                float pixels = float(16 << int((code - 1u) >> 3u));
                int face = mergeFace();

                vec2 spriteSize = pixels * u_TexelSize;
                // the centre went through Sodium's 15 bit texture coordinates, snap the corner back onto the texel grid
                vec2 origin = round((v_MergeUv - spriteSize * 0.5) / u_TexelSize) * u_TexelSize;
                vec2 uv = origin + mergeTransform(t, mergeStandardUv(face, v_MergeLocal)) * spriteSize;

                vec2 dx = dFdx(mergePlane(face, v_MergeLocal));
                vec2 dy = dFdy(mergePlane(face, v_MergeLocal));
                if ((t & 1) == 1) {
                    dx = dx.yx;
                    dy = dy.yx;
                }
                dx *= spriteSize;
                dy *= spriteSize;

                vec2 lo = origin + u_TexelSize * 0.5;
                vec2 hi = origin + spriteSize - u_TexelSize * 0.5;
                return sampleNearest(u_BlockTex, clamp(uv, lo, hi), u_TexelSize, dx, dy, sqrt(dx * dx + dy * dy));
            }

            """;
}
