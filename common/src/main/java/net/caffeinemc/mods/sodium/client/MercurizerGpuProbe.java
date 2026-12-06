package net.caffeinemc.mods.sodium.client;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.FloatBuffer;
import java.util.Arrays;

/**
 * Draws into an offscreen framebuffer and times it with GPU timer queries, so nothing shows on screen and
 * the CPU never waits on glFinish while a sample is taken.
 */
public final class MercurizerGpuProbe {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mercurizer");

    private static final int FILL_LAYERS = 24;
    private static final int TRIANGLES = 1_000_000;
    private static final int RUNS = 9;
    // several times what the fastest desktop cards reach; anything above means the draws were skipped
    private static final double MAX_FILL_MPIXELS_PER_MS = 2000;

    private static final String VERTEX = """
            #version 330 core
            layout(location = 0) in vec3 a_Pos;
            uniform int u_Fullscreen;
            void main() {
                if (u_Fullscreen == 1) {
                    vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2) * 2.0 - 1.0;
                    gl_Position = vec4(p, 0.5, 1.0);
                } else {
                    gl_Position = vec4(a_Pos, 1.0);
                }
            }
            """;

    // a few texture-like operations per pixel, roughly what a terrain fragment costs
    private static final String FRAGMENT = """
            #version 330 core
            out vec4 fragColor;
            void main() {
                vec2 uv = gl_FragCoord.xy * 0.0625;
                vec3 c = vec3(fract(uv.x), fract(uv.y), fract(uv.x + uv.y)) * 0.5 + 0.25;
                fragColor = vec4(c * c, 0.5);
            }
            """;

    // A stand-in for a terrain pixel against the same pixel through the merged path the shader patch adds, which
    // works out the face from screen derivatives and wraps the texture per block before the same lookup. Drawn over
    // the whole screen, the difference is what a merged face costs per pixel on top of a normal one.
    private static final String TERRAIN = """
            #version 330 core
            out vec4 fragColor;
            void main() {
                vec2 uv = gl_FragCoord.xy / 16.0;
                vec2 cell = floor(uv);
                float n = fract(sin(dot(cell, vec2(12.9898, 78.233))) * 43758.5453);
                fragColor = vec4(vec3(n, fract(uv)) * 0.9, 0.5);
            }
            """;

    private static final String MERGED_TERRAIN = """
            #version 330 core
            out vec4 fragColor;
            void main() {
                vec3 p = vec3(gl_FragCoord.xy * 0.03, (gl_FragCoord.x + gl_FragCoord.y) * 0.01);
                vec3 normal = abs(cross(dFdx(p), dFdy(p)));
                vec2 plane = normal.y >= normal.x && normal.y >= normal.z ? p.xz : (normal.z >= normal.x ? p.xy : p.zy);
                vec2 local = fract(plane);
                local = vec2(1.0 - local.y, local.x);
                vec2 size = vec2(0.0625);
                vec2 dx = dFdx(plane) * size;
                vec2 dy = dFdy(plane) * size;
                vec2 origin = round(vec2(0.3) / size) * size;
                vec2 uv = (clamp(origin + local * size, origin + 0.001, origin + size - 0.001) + (dx + dy) * 0.5) * 256.0;
                vec2 cell = floor(uv);
                float n = fract(sin(dot(cell, vec2(12.9898, 78.233))) * 43758.5453);
                fragColor = vec4(vec3(n, fract(uv)) * 0.9, 0.5);
            }
            """;

    public static final class Result {
        public double fillMPixelsPerMs;
        public double trianglesPerMs;
        // extra GPU time of the merged path per million pixels, 0 when it couldn't be measured
        public double mergeShaderNsPerMpx;
        public double cov;
        public boolean supported;
    }

    private MercurizerGpuProbe() {}

    public static Result run(int width, int height) {
        Result result = new Result();
        MercurizerCapabilities caps = MercurizerCapabilities.getCached();
        if (caps == null || !caps.hasTimerQuery) {
            LOGGER.info("[Mercurizer] GPU probe skipped, the driver has no timer queries");
            return result;
        }
        int[] state = saveState();
        int program = 0, fbo = 0, color = 0, depth = 0, vao = 0, vbo = 0;
        int[] queries = new int[RUNS * 2];
        try {
            program = buildProgram(VERTEX, FRAGMENT);
            if (program == 0) return result;

            fbo = GL30.glGenFramebuffers();
            color = GL30.glGenRenderbuffers();
            depth = GL30.glGenRenderbuffers();
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, color);
            GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL11.GL_RGBA8, width, height);
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, depth);
            GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL30.GL_DEPTH24_STENCIL8, width, height);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
            GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL30.GL_RENDERBUFFER, color);
            GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT, GL30.GL_RENDERBUFFER, depth);
            if (GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) return result;

            vao = GL30.glGenVertexArrays();
            GL30.glBindVertexArray(vao);
            vbo = buildTriangles();

            GL11.glViewport(0, 0, width, height);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_BLEND);
            // the game may leave a scissor box or masks set, which would clip the fill layers away
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            GL11.glColorMask(true, true, true, true);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL20.glUseProgram(program);
            int fullscreen = GL20.glGetUniformLocation(program, "u_Fullscreen");

            GL15.glGenQueries(queries);
            long[] fillNs = new long[RUNS];
            long[] triNs = new long[RUNS];
            for (int run = -2; run < RUNS; run++) {
                boolean warmup = run < 0;
                if (!warmup) GL15.glBeginQuery(GL33.GL_TIME_ELAPSED, queries[run * 2]);
                GL20.glUniform1i(fullscreen, 1);
                // blending each layer over the last keeps the driver from skipping hidden ones
                GL11.glEnable(GL11.GL_BLEND);
                for (int i = 0; i < FILL_LAYERS; i++) GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
                GL11.glDisable(GL11.GL_BLEND);
                if (!warmup) GL15.glEndQuery(GL33.GL_TIME_ELAPSED);

                if (!warmup) GL15.glBeginQuery(GL33.GL_TIME_ELAPSED, queries[run * 2 + 1]);
                GL20.glUniform1i(fullscreen, 0);
                GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, TRIANGLES * 3);
                if (!warmup) GL15.glEndQuery(GL33.GL_TIME_ELAPSED);
            }
            for (int run = 0; run < RUNS; run++) {
                fillNs[run] = GL33.glGetQueryObjectui64(queries[run * 2], GL15.GL_QUERY_RESULT);
                triNs[run] = GL33.glGetQueryObjectui64(queries[run * 2 + 1], GL15.GL_QUERY_RESULT);
            }

            double fillMs = median(fillNs) / 1_000_000.0;
            double triMs = median(triNs) / 1_000_000.0;
            double pixels = (double) width * height * FILL_LAYERS / 1_000_000.0;
            result.fillMPixelsPerMs = fillMs > 0 ? pixels / fillMs : 0;
            if (result.fillMPixelsPerMs > MAX_FILL_MPIXELS_PER_MS) {
                LOGGER.warn("[Mercurizer] GPU probe fill rate of {} Mpx/ms isn't plausible, leaving it out", Math.round(result.fillMPixelsPerMs));
                result.fillMPixelsPerMs = 0;
            }
            result.trianglesPerMs = triMs > 0 ? TRIANGLES / triMs : 0;
            result.cov = Math.max(MercurizerBenchmark.coefficientOfVariation(fillNs), MercurizerBenchmark.coefficientOfVariation(triNs));
            result.supported = result.trianglesPerMs > 0;
            // phones keep their own merging rule, so their drivers aren't asked to compile another shader
            if (result.supported && !MercurizerMobile.isMobile()) result.mergeShaderNsPerMpx = measureMergedPath(width, height);
        } catch (RuntimeException e) {
            LOGGER.warn("[Mercurizer] GPU probe failed, skipping it: {}", e.getMessage());
        } finally {
            if (queries[0] != 0) GL15.glDeleteQueries(queries);
            if (vbo != 0) GL15.glDeleteBuffers(vbo);
            if (vao != 0) GL30.glDeleteVertexArrays(vao);
            if (fbo != 0) GL30.glDeleteFramebuffers(fbo);
            if (color != 0) GL30.glDeleteRenderbuffers(color);
            if (depth != 0) GL30.glDeleteRenderbuffers(depth);
            if (program != 0) GL20.glDeleteProgram(program);
            restoreState(state);
        }
        return result;
    }

    private static double measureMergedPath(int width, int height) {
        int plain = 0, merged = 0;
        int[] queries = new int[RUNS * 2];
        try {
            plain = buildProgram(VERTEX, TERRAIN);
            merged = buildProgram(VERTEX, MERGED_TERRAIN);
            if (plain == 0 || merged == 0) return 0;
            GL15.glGenQueries(queries);
            long[] plainNs = new long[RUNS];
            long[] mergedNs = new long[RUNS];
            GL11.glEnable(GL11.GL_BLEND);
            for (int run = -2; run < RUNS; run++) {
                for (int pass = 0; pass < 2; pass++) {
                    int program = pass == 0 ? plain : merged;
                    GL20.glUseProgram(program);
                    GL20.glUniform1i(GL20.glGetUniformLocation(program, "u_Fullscreen"), 1);
                    if (run >= 0) GL15.glBeginQuery(GL33.GL_TIME_ELAPSED, queries[run * 2 + pass]);
                    for (int i = 0; i < FILL_LAYERS; i++) GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
                    if (run >= 0) GL15.glEndQuery(GL33.GL_TIME_ELAPSED);
                }
            }
            GL11.glDisable(GL11.GL_BLEND);
            for (int run = 0; run < RUNS; run++) {
                plainNs[run] = GL33.glGetQueryObjectui64(queries[run * 2], GL15.GL_QUERY_RESULT);
                mergedNs[run] = GL33.glGetQueryObjectui64(queries[run * 2 + 1], GL15.GL_QUERY_RESULT);
            }
            double mpx = (double) width * height * FILL_LAYERS / 1_000_000.0;
            // a GPU where the merged path costs nothing measurable still gets a small number, 0 means unmeasured
            return Math.max(1.0, (median(mergedNs) - median(plainNs)) / mpx);
        } catch (RuntimeException e) {
            LOGGER.warn("[Mercurizer] Merged shader probe failed, skipping it: {}", e.getMessage());
            return 0;
        } finally {
            if (queries[0] != 0) GL15.glDeleteQueries(queries);
            if (plain != 0) GL20.glDeleteProgram(plain);
            if (merged != 0) GL20.glDeleteProgram(merged);
        }
    }

    // small triangles spread over the screen, a bit like far away terrain
    private static int buildTriangles() {
        FloatBuffer data = MemoryUtil.memAllocFloat(TRIANGLES * 9);
        try {
            int side = (int) Math.ceil(Math.sqrt(TRIANGLES));
            float step = 2.0f / side;
            for (int i = 0; i < TRIANGLES; i++) {
                float x = -1.0f + (i % side) * step;
                float y = -1.0f + (i / side) * step;
                data.put(x).put(y).put(0.5f);
                data.put(x + step).put(y).put(0.5f);
                data.put(x).put(y + step).put(0.5f);
            }
            data.flip();
            int vbo = GL15.glGenBuffers();
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, data, GL15.GL_STATIC_DRAW);
            GL20.glEnableVertexAttribArray(0);
            GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, 12, 0L);
            return vbo;
        } finally {
            MemoryUtil.memFree(data);
        }
    }

    private static int buildProgram(String vertex, String fragment) {
        int vs = compile(GL20.GL_VERTEX_SHADER, vertex);
        int fs = compile(GL20.GL_FRAGMENT_SHADER, fragment);
        if (vs == 0 || fs == 0) {
            if (vs != 0) GL20.glDeleteShader(vs);
            if (fs != 0) GL20.glDeleteShader(fs);
            return 0;
        }
        int program = GL20.glCreateProgram();
        GL20.glAttachShader(program, vs);
        GL20.glAttachShader(program, fs);
        GL20.glLinkProgram(program);
        GL20.glDeleteShader(vs);
        GL20.glDeleteShader(fs);
        if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
            LOGGER.warn("[Mercurizer] GPU probe shader didn't link: {}", GL20.glGetProgramInfoLog(program));
            GL20.glDeleteProgram(program);
            return 0;
        }
        return program;
    }

    private static int compile(int type, String source) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);
        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
            LOGGER.warn("[Mercurizer] GPU probe shader didn't compile: {}", GL20.glGetShaderInfoLog(shader));
            GL20.glDeleteShader(shader);
            return 0;
        }
        return shader;
    }

    private static int[] saveState() {
        int[] viewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        return new int[]{
                GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING),
                GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM),
                GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING),
                GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING),
                viewport[0], viewport[1], viewport[2], viewport[3],
                GL11.glIsEnabled(GL11.GL_DEPTH_TEST) ? 1 : 0,
                GL11.glIsEnabled(GL11.GL_CULL_FACE) ? 1 : 0,
                GL11.glIsEnabled(GL11.GL_BLEND) ? 1 : 0,
                GL11.glIsEnabled(GL11.GL_SCISSOR_TEST) ? 1 : 0,
                GL11.glIsEnabled(GL11.GL_STENCIL_TEST) ? 1 : 0,
                colorMask(),
                GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),
                GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),
                GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA)
        };
    }

    private static void restoreState(int[] s) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, s[0]);
        GL20.glUseProgram(s[1]);
        GL30.glBindVertexArray(s[2]);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, s[3]);
        GL11.glViewport(s[4], s[5], s[6], s[7]);
        toggle(GL11.GL_DEPTH_TEST, s[8] == 1);
        toggle(GL11.GL_CULL_FACE, s[9] == 1);
        toggle(GL11.GL_BLEND, s[10] == 1);
        toggle(GL11.GL_SCISSOR_TEST, s[11] == 1);
        toggle(GL11.GL_STENCIL_TEST, s[12] == 1);
        GL11.glColorMask((s[13] & 1) != 0, (s[13] & 2) != 0, (s[13] & 4) != 0, (s[13] & 8) != 0);
        GL14.glBlendFuncSeparate(s[14], s[15], s[16], s[17]);
    }

    private static int colorMask() {
        java.nio.ByteBuffer mask = MemoryUtil.memAlloc(4);
        try {
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, mask);
            return (mask.get(0) != 0 ? 1 : 0) | (mask.get(1) != 0 ? 2 : 0) | (mask.get(2) != 0 ? 4 : 0) | (mask.get(3) != 0 ? 8 : 0);
        } finally {
            MemoryUtil.memFree(mask);
        }
    }

    private static void toggle(int cap, boolean on) {
        if (on) GL11.glEnable(cap);
        else GL11.glDisable(cap);
    }

    private static double median(long[] samples) {
        long[] sorted = Arrays.copyOf(samples, samples.length);
        Arrays.sort(sorted);
        return sorted[sorted.length / 2];
    }
}
