package dev.edonme.mercurizer.mixin.addon;

import dev.edonme.mercurizer.client.MercurizerMenuButton;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PauseScreen.class)
public abstract class MercurizerPauseScreenMixin extends Screen {
    protected MercurizerPauseScreenMixin() { super(null); }

    @Inject(method = "init", at = @At("TAIL"))
    private void addMercurizerButton(CallbackInfo ci) {
        addRenderableWidget(MercurizerMenuButton.create((Screen) (Object) this));
    }
}
