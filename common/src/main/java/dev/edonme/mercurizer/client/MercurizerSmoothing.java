package dev.edonme.mercurizer.client;

import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;

import java.io.IOException;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;

public final class MercurizerSmoothing {
    private static final float[][] JITTER = new float[8][2];
    static {
        for (int i = 0; i < 8; i++) {
            JITTER[i][0] = halton(i + 1, 2) - 0.5f;
            JITTER[i][1] = halton(i + 1, 3) - 0.5f;
        }
    }

    private static int program = -1;
    private static int vao;
    private static int colorUniform, depthUniform, historyUniform, reprojectUniform, jitterUniform, paramsUniform;

    // drawn in turns, a copied image was black on intel

    private static final TextureTarget[] history = new TextureTarget[2];
    private static int latest;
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
        if (program == -1) program = build();
        Minecraft mc = Minecraft.getInstance();
        for (int i = 0; i < 2; i++) {
            if (history[i] == null) {
                history[i] = newTarget(source.width, source.height);
                historyValid = false;
            } else if (history[i].width != source.width || history[i].height != source.height) {
                history[i].resize(source.width, source.height, Minecraft.ON_OSX);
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

        next.bindWrite(true);
        GlStateManager._disableDepthTest();
        GlStateManager._depthMask(false);
        GlStateManager._disableBlend();
        GlStateManager._disableCull();
        GL20.glUseProgram(program);
        bind(0, source.getColorTextureId(), GL11.GL_LINEAR, colorUniform);
        bind(1, source.getDepthTextureId(), GL11.GL_NEAREST, depthUniform);
        bind(2, previous.getColorTextureId(), GL11.GL_LINEAR, historyUniform);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            FloatBuffer matrix = stack.mallocFloat(16);
            reproject.get(matrix);
            GL20.glUniformMatrix4fv(reprojectUniform, false, matrix);
        }
        GL20.glUniform4f(jitterUniform, jitterU, jitterV, 0f, 0f);
        GL20.glUniform4f(paramsUniform, 0.1f, historyValid ? 1f : 0f, 2f, -1f);
        BufferUploader.reset();
        GL30.glBindVertexArray(vao);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
        GL30.glBindVertexArray(0);
        GL20.glUseProgram(0);
        for (int unit = 2; unit >= 0; unit--) {
            GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
            GlStateManager._bindTexture(0);
        }

        GlStateManager._depthMask(true);
        GlStateManager._enableDepthTest();
        GlStateManager._enableCull();

        previousViewProjection.set(viewProjection);
        previousPosition = position;
        latest = 1 - latest;
        historyValid = true;
        frame++;
        return next;
    }

    private static void bind(int unit, int texture, int filter, int uniform) {
        GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
        GlStateManager._bindTexture(texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
        GL20.glUniform1i(uniform, unit);
    }

    private static TextureTarget newTarget(int width, int height) {
        return new TextureTarget(width, height, false, Minecraft.ON_OSX);
    }

    private static int build() {
        int vertex = compile(GL20.GL_VERTEX_SHADER, read("upscale_gl.vsh"));
        int fragment = compile(GL20.GL_FRAGMENT_SHADER, read("smooth.fsh").replace("#version 330", "#version 150"));
        int id = GL20.glCreateProgram();
        GL20.glAttachShader(id, vertex);
        GL20.glAttachShader(id, fragment);
        GL20.glLinkProgram(id);
        GL20.glDeleteShader(vertex);
        GL20.glDeleteShader(fragment);
        if (GL20.glGetProgrami(id, GL20.GL_LINK_STATUS) != GL11.GL_TRUE) {
            String log = GL20.glGetProgramInfoLog(id);
            GL20.glDeleteProgram(id);
            throw new IllegalStateException("smooth program didn't link: " + log);
        }
        colorUniform = GL20.glGetUniformLocation(id, "InSampler");
        depthUniform = GL20.glGetUniformLocation(id, "InDepthSampler");
        historyUniform = GL20.glGetUniformLocation(id, "HistorySampler");
        reprojectUniform = GL20.glGetUniformLocation(id, "Reproject");
        jitterUniform = GL20.glGetUniformLocation(id, "Jitter");
        paramsUniform = GL20.glGetUniformLocation(id, "Params");
        vao = GL30.glGenVertexArrays();
        return id;
    }

    private static int compile(int type, String source) {
        int id = GL20.glCreateShader(type);
        GL20.glShaderSource(id, source);
        GL20.glCompileShader(id);
        if (GL20.glGetShaderi(id, GL20.GL_COMPILE_STATUS) != GL11.GL_TRUE) {
            String log = GL20.glGetShaderInfoLog(id);
            GL20.glDeleteShader(id);
            throw new IllegalStateException("smooth shader didn't compile: " + log);
        }
        return id;
    }

    private static String read(String name) {
        ResourceLocation location = ResourceLocation.fromNamespaceAndPath("mercurizer", "shaders/core/" + name);
        try (InputStream in = Minecraft.getInstance().getResourceManager().open(location)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("missing " + location, e);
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
