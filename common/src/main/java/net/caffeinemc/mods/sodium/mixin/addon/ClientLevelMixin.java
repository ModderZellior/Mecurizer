package net.caffeinemc.mods.sodium.mixin.addon;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.caffeinemc.mods.sodium.client.MercurizerStutterAnalyzer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ClientLevel.class)
public class ClientLevelMixin {
    @WrapOperation(
            method = "update",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/lighting/LevelLightEngine;runLightUpdates()I"))
    // timed so the stutter analysis can tell light spikes apart
    private int timeLightUpdates(LevelLightEngine engine, Operation<Integer> original) {
        long start = System.nanoTime();
        int result = original.call(engine);
        MercurizerStutterAnalyzer.addLightTime(System.nanoTime() - start);
        return result;
    }
}
