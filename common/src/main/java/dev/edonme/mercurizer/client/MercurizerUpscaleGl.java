package dev.edonme.mercurizer.client;

import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

final class MercurizerUpscaleGl {
    private static final int[] PROGRAMS = {-1, -1};
    private static int vao;

    private MercurizerUpscaleGl() {
    }

    static void draw(RenderTarget main, RenderTarget source, MercurizerRenderScale.Method method) {
        int which = method.ordinal();
        if (PROGRAMS[which] == -1) PROGRAMS[which] = build(method == MercurizerRenderScale.Method.SMOOTH ? "upscale_smooth.fsh" : "upscale.fsh");
        int program = PROGRAMS[which];
        main.bindWrite(true);
        GlStateManager._disableDepthTest();
        GlStateManager._depthMask(false);
        GlStateManager._disableBlend();
        GlStateManager._disableCull();
        GL20.glUseProgram(program);
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        GlStateManager._bindTexture(source.getColorTextureId());
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        BufferUploader.reset();
        GL30.glBindVertexArray(vao);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
        GL30.glBindVertexArray(0);
        GL20.glUseProgram(0);
        GlStateManager._bindTexture(0);
        GlStateManager._depthMask(true);
        GlStateManager._enableDepthTest();
        GlStateManager._enableCull();
    }

    private static int build(String shader) {
        int vertex = compile(GL20.GL_VERTEX_SHADER, read("upscale_gl.vsh"));
        int fragment = compile(GL20.GL_FRAGMENT_SHADER, read(shader).replace("#version 330", "#version 150"));
        int id = GL20.glCreateProgram();
        GL20.glAttachShader(id, vertex);
        GL20.glAttachShader(id, fragment);
        GL20.glLinkProgram(id);
        GL20.glDeleteShader(vertex);
        GL20.glDeleteShader(fragment);
        if (GL20.glGetProgrami(id, GL20.GL_LINK_STATUS) != GL11.GL_TRUE) {
            String log = GL20.glGetProgramInfoLog(id);
            GL20.glDeleteProgram(id);
            throw new IllegalStateException("upscale program didn't link: " + log);
        }
        if (vao == 0) vao = GL30.glGenVertexArrays();
        return id;
    }

    private static int compile(int type, String source) {
        int id = GL20.glCreateShader(type);
        GL20.glShaderSource(id, source);
        GL20.glCompileShader(id);
        if (GL20.glGetShaderi(id, GL20.GL_COMPILE_STATUS) != GL11.GL_TRUE) {
            String log = GL20.glGetShaderInfoLog(id);
            GL20.glDeleteShader(id);
            throw new IllegalStateException("upscale shader didn't compile: " + log);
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
}
