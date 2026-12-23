package dev.edonme.mercurizer.mixin.addon;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.edonme.mercurizer.client.mesh.MercurizerShaderGuard;
import dev.edonme.mercurizer.client.mesh.MergeShaderPatch;
import net.caffeinemc.mods.sodium.client.gl.shader.GlProgram;
import net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderInterface;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderOptions;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = ShaderChunkRenderer.class, remap = false)
public class MergeShaderRetryMixin {
    @WrapMethod(method = "createShader")
    private GlProgram<ChunkShaderInterface> mercurizer$retryWithoutPatch(String path, ChunkShaderOptions options,
                                                                         Operation<GlProgram<ChunkShaderInterface>> original) {
        try {
            return original.call(path, options);
        } catch (RuntimeException e) {
            if (!MergeShaderPatch.touched()) throw e;
            MercurizerShaderGuard.failed(path);
            return original.call(path, options);
        }
    }
}
