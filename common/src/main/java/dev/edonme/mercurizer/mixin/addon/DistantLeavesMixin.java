package dev.edonme.mercurizer.mixin.addon;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.edonme.mercurizer.client.mesh.DistantLeaves;
import net.caffeinemc.mods.sodium.client.render.model.AbstractBlockRenderContext;
import net.caffeinemc.mods.sodium.client.world.LevelSlice;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = AbstractBlockRenderContext.class, remap = false)
public class DistantLeavesMixin {
    @Shadow protected LevelSlice slice;
    @Shadow protected BlockState state;
    @Shadow protected BlockPos pos;

    @ModifyReturnValue(method = "shouldDrawSide", at = @At("RETURN"))
    private boolean mercurizer$leaveOutInnerSides(boolean original, Direction side) {
        return original && DistantLeaves.get().keep(this.slice, this.state, this.pos, side);
    }
}
