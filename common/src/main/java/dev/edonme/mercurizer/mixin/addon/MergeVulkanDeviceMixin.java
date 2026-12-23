package dev.edonme.mercurizer.mixin.addon;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vulkan.VulkanDevice;
import com.mojang.blaze3d.vulkan.VulkanRenderPipeline;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderSource;
import dev.edonme.mercurizer.client.mesh.MercurizerShaderGuard;
import dev.edonme.mercurizer.client.mesh.MergeShaderPatch;
import dev.edonme.mercurizer.client.mesh.PatchedShaderSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.Map;

@Mixin(VulkanDevice.class)
public class MergeVulkanDeviceMixin {
    @Shadow @Final private Map<?, ?> shaderCache;

    @WrapMethod(method = "compilePipeline")
    private VulkanRenderPipeline mercurizer$patchAndRetry(RenderPipeline pipeline, ShaderSource source, Operation<VulkanRenderPipeline> original) {
        VulkanRenderPipeline result = original.call(pipeline, new PatchedShaderSource(source));
        if (!result.isValid() && MergeShaderPatch.touched() && "sodium".equals(pipeline.getLocation().getNamespace())) {
            MercurizerShaderGuard.failed(pipeline.getLocation().toString());
            shaderCache.clear();
            result = original.call(pipeline, source);
        }
        return result;
    }
}
