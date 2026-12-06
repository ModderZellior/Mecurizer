package net.caffeinemc.mods.sodium.mixin.addon;

import com.google.common.collect.ImmutableMap;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.shaders.ShaderType;
import net.caffeinemc.mods.sodium.client.mesh.MergeShaderPatch;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Map;

/**
 * Sodium's terrain shaders are loaded by vanilla's shader manager since 26.2, for OpenGL and Vulkan alike, so the
 * merge patch goes on the source as vanilla stores it.
 */
@Mixin(ShaderManager.class)
public class MergeShaderManagerMixin {
    @WrapOperation(method = "loadShader", at = @At(value = "INVOKE",
            target = "Lcom/google/common/collect/ImmutableMap$Builder;put(Ljava/lang/Object;Ljava/lang/Object;)Lcom/google/common/collect/ImmutableMap$Builder;"))
    private static ImmutableMap.Builder<Object, Object> mercurizer$patchSource(ImmutableMap.Builder<Object, Object> builder, Object key, Object source,
                                                                               Operation<ImmutableMap.Builder<Object, Object>> original,
                                                                               Identifier location, Resource resource, ShaderType type,
                                                                               Map<Identifier, Resource> includes, ImmutableMap.Builder<?, ?> output) {
        return original.call(builder, key, MergeShaderPatch.patch(location.getPath(), (String) source));
    }
}
