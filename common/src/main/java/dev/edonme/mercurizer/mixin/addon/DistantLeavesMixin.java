package dev.edonme.mercurizer.mixin.addon;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.edonme.mercurizer.client.mesh.DistantLeaves;
import net.caffeinemc.mods.sodium.client.render.frapi.render.AbstractBlockRenderContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = AbstractBlockRenderContext.class, remap = false)
public class DistantLeavesMixin {
    @Shadow protected BlockAndTintGetter level;
    @Shadow protected BlockState state;
    @Shadow protected BlockPos pos;

    @ModifyExpressionValue(method = "isFaceCulled", at = @At(value = "INVOKE",
            target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/pipeline/BlockOcclusionCache;shouldDrawSide"))
    private boolean mercurizer$leaveOutInnerSides(boolean original, Direction side) {
        return original && DistantLeaves.get().keep(this.level, this.state, this.pos, side);
    }
}
