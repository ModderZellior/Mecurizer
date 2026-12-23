package dev.edonme.mercurizer.mixin.addon;

import dev.edonme.mercurizer.client.MercurizerRenderScale;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.DefaultShaderInterface;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DefaultShaderInterface.class)
public class MipShiftUniformMixin {
    @Unique private static int mercurizer$program = -1;
    @Unique private static int mercurizer$location = -1;
    @Unique private static boolean mercurizer$used;

    @Inject(method = "setupState", at = @At("RETURN"))
    private void mercurizer$setLodBias(CallbackInfo ci) {
        float scale = MercurizerRenderScale.lodScale();
        if (scale >= 1.0f && !mercurizer$used) return;
        mercurizer$used = true;
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        if (program == 0) return;
        if (program != mercurizer$program) {
            mercurizer$program = program;
            mercurizer$location = GL20.glGetUniformLocation(program, "u_MercurizerLodBias");
        }
        if (mercurizer$location < 0) return;
        GL20.glUniform1f(mercurizer$location, (float) (Math.log(scale) / Math.log(2)));
    }
}
