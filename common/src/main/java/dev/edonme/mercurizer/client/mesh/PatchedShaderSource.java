package dev.edonme.mercurizer.client.mesh;

import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.shaders.ShaderType;
import net.minecraft.resources.Identifier;

public record PatchedShaderSource(ShaderSource source) implements ShaderSource {
    @Override
    public String get(Identifier location, ShaderType type) {
        String text = source.get(location, type);
        return text == null ? null : MergeShaderPatch.patch(location.getPath() + (type == ShaderType.VERTEX ? ".vsh" : ".fsh"), text);
    }
}
