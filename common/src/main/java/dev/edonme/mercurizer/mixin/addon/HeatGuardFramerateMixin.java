package dev.edonme.mercurizer.mixin.addon;

import net.minecraft.client.Minecraft;
import dev.edonme.mercurizer.client.MercurizerHeatGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public class HeatGuardFramerateMixin {
    @Inject(method = "getFramerateLimit", at = @At("RETURN"), cancellable = true)
    private void mercurizer$holdWhileHot(CallbackInfoReturnable<Integer> cir) {
        int cap = MercurizerHeatGuard.cap();
        if (cap > 0 && cir.getReturnValueI() > cap) cir.setReturnValue(cap);
    }
}
