package dev.edonme.mercurizer.mixin.addon;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import dev.edonme.mercurizer.client.mesh.MercurizerShaderGuard;
import dev.edonme.mercurizer.client.mesh.MergeShaderPatch;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

@Mixin(PipelineCache.class)
public class MergePipelineCacheMixin {
    @WrapOperation(method = "get", at = @At(value = "INVOKE",
            target = "Lcom/mojang/renderpearl/api/device/GpuDevice;compilePipeline(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lcom/mojang/renderpearl/api/pipeline/ShaderSource;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<?> mercurizer$patchSource(GpuDevice device, RenderPipeline pipeline, ShaderSource source, Executor executor,
                                                        Operation<CompletableFuture<?>> original) {
        ShaderSource patched = new ShaderSource() {
            @Override
            public String getShader(Identifier location, ShaderType type) {
                String text = source.getShader(location, type);
                return text == null ? null : MergeShaderPatch.patch(location.getPath() + (type == ShaderType.VERTEX ? ".vsh" : ".fsh"), text);
            }

            @Override
            public CachedIncludeSource getInclude(Identifier location) {
                return source.getInclude(location);
            }

            @Override
            public void close() {
            }
        };
        return original.call(device, pipeline, patched, executor);
    }

    @WrapMethod(method = "get")
    private CompiledRenderPipeline mercurizer$retryWithoutPatch(RenderPipeline pipeline, Operation<CompiledRenderPipeline> original) {
        CompiledRenderPipeline result = original.call(pipeline);
        if (result == null && MergeShaderPatch.touched() && "sodium".equals(pipeline.getLocation().getNamespace())) {
            MercurizerShaderGuard.failed(pipeline.getLocation().toString());
            result = original.call(pipeline);
        }
        return result;
    }
}
