package dev.edonme.mercurizer.client;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.Camera;
import org.joml.Quaternionf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;
import java.util.OptionalInt;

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
            .withLocation(ResourceLocation.fromNamespaceAndPath("mercurizer", "pipeline/smooth"))
            .withVertexShader("core/blit_screen")
            .withFragmentShader(ResourceLocation.fromNamespaceAndPath("mercurizer", "core/smooth"))
            .withSampler("InSampler")
            .withSampler("InDepthSampler")
            .withSampler("HistorySampler")
            .withUniform("SmoothInfo", UniformType.UNIFORM_BUFFER)
            .withVertexFormat(DefaultVertexFormat.POSITION, VertexFormat.Mode.QUADS)
            .withDepthWrite(false)
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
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

    private MercurizerSmoothing() {
    }

    static boolean active() {
        return MercurizerRenderScale.method == MercurizerRenderScale.Method.SMOOTH;
    }

    public static void jitter(Matrix4f drawn, Camera camera) {
        jittered = false;
        if (!active() || drawn == null || camera == null) return;
        int[] size = MercurizerRenderScale.scaledSize();
        if (size == null) return;
        projection.set(drawn);
        view.rotation(camera.rotation().conjugate(new Quaternionf()));
        position = camera.getPosition();

        float[] j = JITTER[frame & 7];
        float dx = j[0] * 2f / size[0], dy = j[1] * 2f / size[1];
        drawn.m00(drawn.m00() + dx * drawn.m03()).m10(drawn.m10() + dx * drawn.m13())
                .m20(drawn.m20() + dx * drawn.m23()).m30(drawn.m30() + dx * drawn.m33())
                .m01(drawn.m01() + dy * drawn.m03()).m11(drawn.m11() + dy * drawn.m13())
                .m21(drawn.m21() + dy * drawn.m23()).m31(drawn.m31() + dy * drawn.m33());
        jitterU = dx * 0.5f;
        jitterV = dy * 0.5f;
        jittered = true;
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
                history[i] = new TextureTarget("Mercurizer history", source.width, source.height, false);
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
        boolean zeroToOne = false; // OpenGL only here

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
        RenderSystem.AutoStorageIndexBuffer indices = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
        GpuBuffer indexBuffer = indices.getBuffer(6);
        try (RenderPass pass = encoder.createRenderPass(() -> "Mercurizer smoothing", target.getColorTextureView(), OptionalInt.empty())) {
            pass.setPipeline(RESOLVE);
            RenderSystem.bindDefaultUniforms(pass);
            pass.setVertexBuffer(0, RenderSystem.getQuadVertexBuffer());
            pass.setIndexBuffer(indexBuffer, indices.type());
            source.getColorTexture().setTextureFilter(FilterMode.LINEAR, false);
            source.getDepthTexture().setTextureFilter(FilterMode.NEAREST, false);
            previous.getColorTexture().setTextureFilter(FilterMode.LINEAR, false);
            pass.bindSampler("InSampler", source.getColorTextureView());
            pass.bindSampler("InDepthSampler", source.getDepthTextureView());
            pass.bindSampler("HistorySampler", previous.getColorTextureView());
            pass.setUniform("SmoothInfo", info.slice());
            pass.drawIndexed(0, 0, 6, 1);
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
