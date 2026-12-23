package dev.edonme.mercurizer.mixin.addon;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.edonme.mercurizer.client.MercurizerCrowdLimit;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EntityRenderDispatcher.class)
public class CrowdLimitMixin {
    @ModifyReturnValue(method = "shouldRender", at = @At("RETURN"))
    private boolean mercurizer$leaveOutDistantMobs(boolean original, Entity entity, Frustum frustum, double x, double y, double z, float partialTick) {
        return original && MercurizerCrowdLimit.keep(entity, x, y, z);
    }
}
