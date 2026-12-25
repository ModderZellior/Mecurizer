package dev.edonme.mercurizer.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.GpuFence;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.Optional;
import java.util.OptionalLong;

public final class MercurizerGpuProbe {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mercurizer");

    private static final int FILL_LAYERS = 24;
    private static final int TRIANGLES = 1_000_000;
    private static final int RUNS = 9;
    private static final double MAX_FILL_MPIXELS_PER_MS = 2000;
    private static final long FENCE_TIMEOUT_NS = 5_000_000_000L;

    private static final Identifier FILL_VERTEX = Identifier.fromNamespaceAndPath("mercurizer", "probe/fill");
    private static final Identifier GRID_VERTEX = Identifier.fromNamespaceAndPath("mercurizer", "probe/grid");
    private static final Identifier FRAGMENT = Identifier.fromNamespaceAndPath("mercurizer", "probe/color");
    private static final Identifier TERRAIN_FRAGMENT = Identifier.fromNamespaceAndPath("mercurizer", "probe/terrain");
    private static final Identifier MERGED_FRAGMENT = Identifier.fromNamespaceAndPath("mercurizer", "probe/merged_terrain");

    private static final String FILL_VERTEX_SOURCE = """
            #version 330
            #extension GL_ARB_separate_shader_objects : require

            void main() {
                int corner = gl_VertexIndex % 3;
                vec2 p = vec2((corner << 1) & 2, corner & 2) * 2.0 - 1.0;
                gl_Position = vec4(p, 0.5, 1.0);
            }
            """;

    private static final String GRID_VERTEX_SOURCE = """
            #version 330
            #extension GL_ARB_separate_shader_objects : require

            const int SIDE = 1000;

            void main() {
                int cell = gl_VertexIndex / 3;
                int corner = gl_VertexIndex % 3;
                float step = 2.0 / float(SIDE);
                vec2 p = vec2(float(cell % SIDE), float(cell / SIDE)) * step - 1.0;
                if (corner == 1) p.x += step;
                if (corner == 2) p.y += step;
                gl_Position = vec4(p, 0.5, 1.0);
            }
            """;

    private static final String FRAGMENT_SOURCE = """
            #version 330
            #extension GL_ARB_separate_shader_objects : require

            layout(location = 0) out vec4 fragColor;

            void main() {
                vec2 uv = gl_FragCoord.xy * 0.0625;
                vec3 c = vec3(fract(uv.x), fract(uv.y), fract(uv.x + uv.y)) * 0.5 + 0.25;
                fragColor = vec4(c * c, 0.5);
            }
            """;

    private static final String TERRAIN_SOURCE = """
            #version 330
            #extension GL_ARB_separate_shader_objects : require

            layout(location = 0) out vec4 fragColor;

            void main() {
                vec2 uv = gl_FragCoord.xy / 16.0;
                vec2 cell = floor(uv);
                float n = fract(sin(dot(cell, vec2(12.9898, 78.233))) * 43758.5453);
                fragColor = vec4(vec3(n, fract(uv)) * 0.9, 0.5);
            }
            """;

    private static final String MERGED_SOURCE = """
            #version 330
            #extension GL_ARB_separate_shader_objects : require

            layout(location = 0) out vec4 fragColor;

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

    private static final RenderPipeline FILL = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("mercurizer", "pipeline/probe_fill"))
            .withVertexShader(FILL_VERTEX)
            .withFragmentShader(FRAGMENT)
            .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL))
            .withCull(false)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .build();

    private static final RenderPipeline GRID = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("mercurizer", "pipeline/probe_grid"))
            .withVertexShader(GRID_VERTEX)
            .withFragmentShader(FRAGMENT)
            .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL))
            .withCull(false)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .build();

    private static final RenderPipeline TERRAIN = fillWith("probe_terrain", TERRAIN_FRAGMENT);
    private static final RenderPipeline MERGED = fillWith("probe_merged_terrain", MERGED_FRAGMENT);

    private static CompiledRenderPipeline compiledFill;
    private static CompiledRenderPipeline compiledGrid;
    private static CompiledRenderPipeline compiledTerrain;
    private static CompiledRenderPipeline compiledMerged;

    private static RenderPipeline fillWith(String name, Identifier fragment) {
        return RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("mercurizer", "pipeline/" + name))
                .withVertexShader(FILL_VERTEX)
                .withFragmentShader(fragment)
                .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL))
                .withCull(false)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .build();
    }

    public static final class Result {
        public double fillMPixelsPerMs;
        public double trianglesPerMs;
        public double mergeShaderNsPerMpx;
        public double cov;
        public boolean supported;
    }

    private MercurizerGpuProbe() {}

    public static Result run(int width, int height) {
        Result result = new Result();
        GpuTexture target = null;
        GpuTextureView view = null;
        GpuQueryPool queries = null;
        try {
            GpuDevice device = RenderSystem.getDevice();
            compiledFill = compile(device, FILL, compiledFill);
            compiledGrid = compile(device, GRID, compiledGrid);
            try {
                compiledTerrain = compile(device, TERRAIN, compiledTerrain);
                compiledMerged = compile(device, MERGED, compiledMerged);
            } catch (RuntimeException e) {
                LOGGER.warn("[Mercurizer] Merged shader probe didn't compile, skipping it: {}", e.getMessage());
                compiledTerrain = null;
                compiledMerged = null;
            }
            if (compiledFill == null || compiledGrid == null) {
                LOGGER.warn("[Mercurizer] GPU probe shader didn't compile, skipping it");
                return result;
            }

            target = device.createTexture(() -> "Mercurizer GPU probe", GpuTexture.USAGE_RENDER_ATTACHMENT, GpuFormat.RGBA8_UNORM, width, height, 1, 1);
            view = device.createTextureView(target);
            boolean merged = compiledTerrain != null && compiledMerged != null;
            queries = device.createTimestampQueryPool(RUNS * 8);

            CommandEncoder encoder = device.createCommandEncoder();
            for (int run = -2; run < RUNS; run++) {
                boolean warmup = run < 0;
                if (!warmup) encoder.writeTimestamp(queries, run * 4);
                draw(encoder, view, compiledFill, FILL_LAYERS * 3);
                if (!warmup) encoder.writeTimestamp(queries, run * 4 + 1);
                if (!warmup) encoder.writeTimestamp(queries, run * 4 + 2);
                draw(encoder, view, compiledGrid, TRIANGLES * 3);
                if (!warmup) encoder.writeTimestamp(queries, run * 4 + 3);
                if (!merged) continue;
                int base = RUNS * 4 + run * 4;
                if (!warmup) encoder.writeTimestamp(queries, base);
                draw(encoder, view, compiledTerrain, FILL_LAYERS * 3);
                if (!warmup) encoder.writeTimestamp(queries, base + 1);
                if (!warmup) encoder.writeTimestamp(queries, base + 2);
                draw(encoder, view, compiledMerged, FILL_LAYERS * 3);
                if (!warmup) encoder.writeTimestamp(queries, base + 3);
            }
            try (GpuFence fence = encoder.createFence()) {
                encoder.submit();
                if (!fence.awaitCompletion(FENCE_TIMEOUT_NS)) {
                    LOGGER.warn("[Mercurizer] GPU probe didn't finish in time, skipping it");
                    return result;
                }
            }

            OptionalLong[] stamps = queries.getValues(0, merged ? RUNS * 8 : RUNS * 4);
            double period = device.getDeviceInfo().timestampPeriod();
            long[] fillNs = elapsed(stamps, 0, period);
            long[] triNs = elapsed(stamps, 2, period);
            long[] plainNs = merged ? elapsed(stamps, RUNS * 4, period) : null;
            long[] mergedNs = merged ? elapsed(stamps, RUNS * 4 + 2, period) : null;
            if (median(fillNs) <= 0 || median(triNs) <= 0) {
                LOGGER.info("[Mercurizer] No usable GPU timestamps, timing the probe with fences");
                fillNs = timeWithFences(device, view, compiledFill, FILL_LAYERS * 3);
                triNs = timeWithFences(device, view, compiledGrid, TRIANGLES * 3);
                plainNs = merged ? timeWithFences(device, view, compiledTerrain, FILL_LAYERS * 3) : null;
                mergedNs = merged ? timeWithFences(device, view, compiledMerged, FILL_LAYERS * 3) : null;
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
            if (result.supported && merged) {
                if (median(plainNs) >= 0 && median(mergedNs) >= 0) {
                    result.mergeShaderNsPerMpx = Math.max(1.0, (median(mergedNs) - median(plainNs)) / pixels);
                }
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[Mercurizer] GPU probe failed, skipping it: {}", e.getMessage());
        } finally {
            if (queries != null) queries.close();
            if (view != null) view.close();
            if (target != null) target.close();
        }
        return result;
    }

    private static CompiledRenderPipeline compile(GpuDevice device, RenderPipeline pipeline, CompiledRenderPipeline previous) {
        if (previous != null && !previous.isClosed()) return previous;
        return device.compilePipeline(pipeline, new Source(), Runnable::run).join().finishCompile();
    }

    private static void draw(CommandEncoder encoder, GpuTextureView view, CompiledRenderPipeline pipeline, int vertices) {
        try (RenderPass pass = encoder.createRenderPass(() -> "Mercurizer GPU probe", view, Optional.empty())) {
            pass.setPipeline(pipeline);
            pass.draw(vertices, 1, 0, 0);
        }
    }

    private static long[] elapsed(OptionalLong[] stamps, int first, double period) {
        long[] ns = new long[RUNS];
        for (int run = 0; run < RUNS; run++) {
            OptionalLong start = stamps[first + run * 4];
            OptionalLong end = stamps[first + run * 4 + 1];
            ns[run] = start.isEmpty() || end.isEmpty() ? -1 : Math.round((end.getAsLong() - start.getAsLong()) * period);
        }
        return ns;
    }

    private static long[] timeWithFences(GpuDevice device, GpuTextureView view, CompiledRenderPipeline pipeline, int vertices) {
        long[] ns = new long[RUNS];
        for (int run = -2; run < RUNS; run++) {
            CommandEncoder encoder = device.createCommandEncoder();
            long start = System.nanoTime();
            draw(encoder, view, pipeline, vertices);
            try (GpuFence fence = encoder.createFence()) {
                encoder.submit();
                if (!fence.awaitCompletion(FENCE_TIMEOUT_NS)) throw new IllegalStateException("the graphics card didn't finish in time");
            }
            if (run >= 0) ns[run] = System.nanoTime() - start;
        }
        return ns;
    }

    private static double median(long[] samples) {
        long[] sorted = Arrays.copyOf(samples, samples.length);
        Arrays.sort(sorted);
        return sorted[sorted.length / 2];
    }

    private static final class Source implements ShaderSource {
        @Override
        public String getShader(Identifier id, ShaderType type) {
            if (type == ShaderType.FRAGMENT) {
                if (id.equals(TERRAIN_FRAGMENT)) return TERRAIN_SOURCE;
                if (id.equals(MERGED_FRAGMENT)) return MERGED_SOURCE;
                return FRAGMENT_SOURCE;
            }
            return id.equals(GRID_VERTEX) ? GRID_VERTEX_SOURCE : FILL_VERTEX_SOURCE;
        }

        @Override
        public CachedIncludeSource getInclude(Identifier id) {
            return CachedIncludeSource.createError("the probe shaders have no includes");
        }

        @Override
        public void close() {
        }
    }
}
