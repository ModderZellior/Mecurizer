package dev.edonme.mercurizer.mixin.addon;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.PipelineBuilder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import dev.edonme.mercurizer.client.mesh.MergeShaderPatch;
import dev.edonme.mercurizer.client.mesh.MercurizerShaderGuard;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PipelineBuilder.class)
public class MergePipelineBuilderMixin {
    @WrapOperation(method = "generateBackendCreateInfo", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/pipeline/PipelineBuilder;loadShaderSource(Lnet/minecraft/resources/Identifier;Lcom/mojang/renderpearl/api/pipeline/ShaderType;Lcom/mojang/blaze3d/pipeline/ShaderSource;)Ljava/lang/String;"))
    private String mercurizer$patchSource(Identifier location, ShaderType type, ShaderSource source, Operation<String> original) {
        String text = original.call(location, type, source);
        return text == null ? null : MergeShaderPatch.patch(location.getPath() + type.getExtension(), text);
    }

    @WrapMethod(method = "compilePipeline(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lcom/mojang/renderpearl/api/pipeline/RenderPassLayout$Subpass;Lcom/mojang/blaze3d/pipeline/ShaderSource;)Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline$Pending;")
    private CompiledRenderPipeline.Pending mercurizer$retryWithoutPatch(RenderPipeline pipeline, RenderPassLayout.Subpass subpass, ShaderSource source,
                                                                       Operation<CompiledRenderPipeline.Pending> original) {
        CompiledRenderPipeline.Pending result = original.call(pipeline, subpass, source);
        if (result == CompiledRenderPipeline.Pending.NULL && MergeShaderPatch.touched()
                && "sodium".equals(pipeline.getLocation().getNamespace())) {
            MercurizerShaderGuard.failed(pipeline.getLocation().toString());
            result = original.call(pipeline, subpass, source);
        }
        return result;
    }
}
