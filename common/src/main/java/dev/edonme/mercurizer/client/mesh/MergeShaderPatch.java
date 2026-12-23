package dev.edonme.mercurizer.client.mesh;

import java.nio.charset.StandardCharsets;
import java.io.InputStream;
import java.io.IOException;
import dev.edonme.mercurizer.client.MercurizerMobile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class MergeShaderPatch {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mercurizer");

    private static final String VERTEX = "blocks/block_layer_opaque.vsh";
    private static final String FRAGMENT = "blocks/block_layer_opaque.fsh";

    private static volatile boolean vertexDone, fragmentDone, mipDone;
    private static volatile boolean disabled;

    private MergeShaderPatch() {
    }

    public static boolean patched() {
        return vertexDone && fragmentDone;
    }

    public static boolean touched() {
        return vertexDone || fragmentDone || mipDone;
    }

    public static void disable() {
        disabled = true;
        vertexDone = false;
        fragmentDone = false;
        mipDone = false;
    }

    public static String patch(String path, String source) {
        if ((path.endsWith(VERTEX) || path.endsWith(FRAGMENT)) && (disabled || !MercurizerMobile.allowShaderPatch())) return source;
        if (path.endsWith(VERTEX)) {
            String out = vertex(source);
            vertexDone = out != null;
            return mipShift(out != null ? out : source, false);
        }
        if (path.endsWith(FRAGMENT)) {
            String out = fragment(source);
            fragmentDone = out != null;
            return mipShift(out != null ? out : source, true);
        }
        return source;
    }

    private static final String GLOBALS_LAST = "bool u_UseRGSS;";
    private static final String WORLD_SCALE = "clamp(u_MercurizerWorldScale, 0.25, 1.0)";

    private static final Pattern GLOBALS_INCLUDE = Pattern.compile("(?m)^#(?:include|import|moj_import)[ \\t]+<sodium:(?:include/)?globals\\.glsl>[ \\t]*$");
    private static String globals;

    private static String withGlobals(String src) {
        Matcher include = GLOBALS_INCLUDE.matcher(src);
        if (src.contains(GLOBALS_LAST) || !include.find()) return src;
        if (globals == null) {
            try (InputStream in = MergeShaderPatch.class.getResourceAsStream("/assets/sodium/shaders/include/globals.glsl")) {
                globals = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                globals = "";
            }
        }
        if (!globals.contains(GLOBALS_LAST)) return src;
        return src.substring(0, include.start()) + globals + src.substring(include.end());
    }

    private static String mipShift(String src, boolean fragment) {
        src = withGlobals(src);
        int end = src.indexOf(GLOBALS_LAST);
        if (end < 0 || src.contains("u_MercurizerWorldScale")) return src;
        end += GLOBALS_LAST.length();
        String out = src.substring(0, end) + "\n    float u_MercurizerWorldScale;" + src.substring(end);
        if (fragment) {
            out = out.replace("dFdx(uv);", "dFdx(uv) * " + WORLD_SCALE + ";")
                    .replace("dFdy(uv);", "dFdy(uv) * " + WORLD_SCALE + ";")
                    .replace("dFdx(mergePlane(face, v_MergeLocal));", "dFdx(mergePlane(face, v_MergeLocal)) * " + WORLD_SCALE + ";")
                    .replace("dFdy(mergePlane(face, v_MergeLocal));", "dFdy(mergePlane(face, v_MergeLocal)) * " + WORLD_SCALE + ";");
        }
        mipDone = true;
        return out;
    }

    private static String vertex(String src) {
        scanLocations(src, "out");
        String decl = "flat out uint v_Material;";
        String assign = "v_Material = _material_params;";
        String positionLine = "vec3 position = _vert_position + translation;";
        if (!src.contains(positionLine)) {
            positionLine = "vec3 position = (_vert_position + translation) - u_CameraOffset;";
        }
        if (!src.contains(decl) && src.contains("out vec2 v_TexCoord;") && src.contains(positionLine)) {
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
        scanLocations(src, "in");
        String decl = "flat in uint v_Material;";
        String main = "void main() {";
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

    private static final int FIRST_LOCATION = 8;

    private static final Pattern VARYING_LOCATION = Pattern.compile(
            "layout\\s*\\(\\s*location\\s*=\\s*(\\d+)\\s*\\)\\s*(?:flat\\s+|smooth\\s+|noperspective\\s+)*(in|out)\\s+(\\w+)\\s+(\\w+)");

    private static volatile int firstFree = FIRST_LOCATION;

    private static void scanLocations(String src, String direction) {
        firstFree = Math.max(firstFree, firstFreeLocation(src, direction));
    }

    private static String location(String src, int index) {
        if (!src.contains("layout(location = ")) return "";
        return "layout(location = " + (firstFree + index) + ") ";
    }

    private static int firstFreeLocation(String src, String direction) {
        int free = 0;
        Matcher m = VARYING_LOCATION.matcher(src);
        while (m.find()) {
            if (!m.group(2).equals(direction)) continue;
            int slots = m.group(3).startsWith("mat4") ? 4 : m.group(3).startsWith("mat3") ? 3 : m.group(3).startsWith("mat2") ? 2 : 1;
            free = Math.max(free, Integer.parseInt(m.group(1)) + slots);
        }
        return Math.max(free, FIRST_LOCATION);
    }

    private static final String MODERN_SAMPLE = "vec4 color = u_UseRGSS ? sampleRGSS(u_BlockTex, v_TexCoord, u_TexelSize) : sampleNearest(u_BlockTex, v_TexCoord, u_TexelSize);";
    private static final String CLASSIC_SAMPLE = "vec4 color = texture(u_BlockTex, v_TexCoord, lodBias);";
    private static final String LEGACY_SAMPLE = "vec4 diffuseColor = texture(u_BlockTex, v_TexCoord, v_MaterialMipBias);";
    private static final String MIPS_CLASSIC = "!_material_use_mips(v_Material)";
    private static final String MIPS_LEGACY = "v_MaterialMipBias < 0.0";
    private static final String MODERN_LOOKUP = "return sampleNearest(u_BlockTex, clamp(uv, lo, hi), u_TexelSize, dx, dy, sqrt(dx * dx + dy * dy));";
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
                if (n.y >= n.x && n.y >= n.z) return v_MergeView.y < 0.0 ? 1 : 0;
                if (n.z >= n.x) return v_MergeView.z < 0.0 ? 3 : 2;
                return v_MergeView.x < 0.0 ? 5 : 4;
            }

            vec4 mergeSample(uint code) {
                int t = int((code - 1u) & 7u);
                float pixels = float(16 << int((code - 1u) >> 3u));
                int face = mergeFace();

                vec2 spriteSize = pixels * u_TexelSize;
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
