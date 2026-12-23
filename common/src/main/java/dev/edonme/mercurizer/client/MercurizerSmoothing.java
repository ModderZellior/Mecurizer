package dev.edonme.mercurizer.client;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;

public final class MercurizerSmoothing {
    private static final float[][] JITTER = new float[8][2];
    static {
        for (int i = 0; i < 8; i++) {
            JITTER[i][0] = halton(i + 1, 2) - 0.5f;
            JITTER[i][1] = halton(i + 1, 3) - 0.5f;
        }
    }

    private static final int INFO_SIZE = 64 + 16 + 16;

    private static final RenderPipeline RESOLVE = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("mercurizer", "pipeline/smooth"))
            .withVertexShader("core/screentriangle")
            .withFragmentShader(Identifier.fromNamespaceAndPath("mercurizer", "core/smooth"))
            .withBindGroupLayout(BindGroupLayout.builder()
                    .withUniform("InSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                    .withUniform("InDepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                    .withUniform("HistorySampler", UniformType.COMBINED_IMAGE_SAMPLER)
                    .withUniform("SmoothInfo", UniformType.UNIFORM_BUFFER)
                    .build())
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .build();

    // drawn in turns, a copied image was black on intel

    private static final TextureTarget[] history = new TextureTarget[2];
    private static int latest;
    private static GpuBuffer info;
    private static boolean historyValid;
    private static int frame;

    private static final Matrix4f projection = new Matrix4f();
    private static final Matrix4f view = new Matrix4f();
    private static Vec3 position = Vec3.ZERO;
    private static final Matrix4f previousViewProjection = new Matrix4f();
    private static Vec3 previousPosition = Vec3.ZERO;
    private static ClientLevel previousLevel;

    private static float jitterU, jitterV;
    private static boolean jittered;
    private static final Matrix4f saved = new Matrix4f();

    private MercurizerSmoothing() {
    }

    static boolean active() {
        return MercurizerRenderScale.method == MercurizerRenderScale.Method.SMOOTH;
    }

    public static void jitter(CameraRenderState camera) {
        jittered = false;
        if (!active() || camera == null || camera.projectionMatrix == null) return;
        int[] size = MercurizerRenderScale.scaledSize();
        if (size == null) return;
        view.set(camera.viewRotationMatrix);
        position = camera.pos;
        saved.set(camera.projectionMatrix);

        float[] j = JITTER[frame & 7];
        Matrix4f shifted = camera.projectionMatrix;
        shifted.m20(shifted.m20() - j[0] * 2f / size[0]);
        shifted.m21(shifted.m21() - j[1] * 2f / size[1]);
        Vector4f a = saved.transform(new Vector4f(0.3f, 0.2f, -10f, 1f));
        Vector4f b = shifted.transform(new Vector4f(0.3f, 0.2f, -10f, 1f));
        jitterU = (b.x / b.w - a.x / a.w) * 0.5f;
        jitterV = (b.y / b.w - a.y / a.w) * 0.5f;
        jittered = true;
    }

    public static void capture(Matrix4f drawn) {
        if (!jittered) return;
        float dx = jitterU * 2f, dy = jitterV * 2f;
        projection.set(drawn)
                .m00(drawn.m00() - dx * drawn.m03()).m10(drawn.m10() - dx * drawn.m13())
                .m20(drawn.m20() - dx * drawn.m23()).m30(drawn.m30() - dx * drawn.m33())
                .m01(drawn.m01() - dy * drawn.m03()).m11(drawn.m11() - dy * drawn.m13())
                .m21(drawn.m21() - dy * drawn.m23()).m31(drawn.m31() - dy * drawn.m33());
    }

    public static void unjitter(CameraRenderState camera) {
        if (!jittered || camera == null || camera.projectionMatrix == null) return;
        camera.projectionMatrix.set(saved);
    }

    static RenderTarget combine(RenderTarget source) {
        if (!active() || !jittered) {
            historyValid = false;
            return source;
        }
        jittered = false;
        Minecraft mc = Minecraft.getInstance();
        for (int i = 0; i < 2; i++) {
            if (history[i] == null) {
                history[i] = new TextureTarget("Mercurizer history", source.width, source.height, GpuFormat.RGBA8_UNORM, null);
                historyValid = false;
            } else if (history[i].width != source.width || history[i].height != source.height) {
                history[i].resize(source.width, source.height);
                historyValid = false;
            }
        }
        TextureTarget previous = history[latest];
        TextureTarget next = history[1 - latest];
        if (mc.level != previousLevel || position.distanceToSqr(previousPosition) > 64) historyValid = false;
        previousLevel = mc.level;

        Matrix4f viewProjection = new Matrix4f(projection).mul(view);
        Vec3 moved = position.subtract(previousPosition);
        Matrix4f reproject = new Matrix4f(previousViewProjection)
                .translate((float) moved.x, (float) moved.y, (float) moved.z)
                .mul(new Matrix4f(viewProjection).invert());
        boolean zeroToOne = RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();

        if (info == null) {
            info = RenderSystem.getDevice().createBuffer(() -> "Mercurizer smoothing info", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, INFO_SIZE);
        }
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = Std140Builder.onStack(stack, INFO_SIZE)
                    .putMat4f(reproject)
                    .putVec4(jitterU, jitterV, 0f, 0f)
                    .putVec4(0.1f, historyValid ? 1f : 0f, zeroToOne ? 1f : 2f, zeroToOne ? 0f : -1f)
                    .get();
            encoder.writeToBuffer(info.slice(), data);
        }
        draw(encoder, next, source, previous);

        previousViewProjection.set(viewProjection);
        previousPosition = position;
        latest = 1 - latest;
        historyValid = true;
        frame++;
        return next;
    }

    private static void draw(CommandEncoder encoder, RenderTarget target, RenderTarget source, RenderTarget previous) {
        try (RenderPass pass = encoder.createRenderPass(() -> "Mercurizer smoothing", RenderPassLayouts.COLOR_ONLY, target.getColorTextureView())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(RESOLVE, pass.activeSubpass()));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("InSampler", source.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("InDepthSampler", source.getDepthTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.setUniform("HistorySampler", previous.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("SmoothInfo", info.slice());
            pass.draw(3, 1, 0, 0);
        }
    }

    private static float halton(int index, int base) {
        float f = 1f, r = 0f;
        while (index > 0) {
            f /= base;
            r += f * (index % base);
            index /= base;
        }
        return r;
    }
}
