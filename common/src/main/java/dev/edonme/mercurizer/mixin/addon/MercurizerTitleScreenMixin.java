package dev.edonme.mercurizer.mixin.addon;

import dev.edonme.mercurizer.client.MercurizerBenchmarkController;
import dev.edonme.mercurizer.client.MercurizerBenchmarkScreen;
import dev.edonme.mercurizer.client.MercurizerCapabilities;
import dev.edonme.mercurizer.client.MercurizerIGpuWarningScreen;
import dev.edonme.mercurizer.client.MercurizerMenuButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TitleScreen.class)
public abstract class MercurizerTitleScreenMixin extends Screen {
    protected MercurizerTitleScreenMixin() { super(null); }

    @Inject(method = "init", at = @At("HEAD"), cancellable = true)
    private void checkScreens(CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (MercurizerBenchmarkController.shouldShowBenchmarkScreen(mc)) {
            mc.setScreen(new MercurizerBenchmarkScreen((Screen) (Object) this));
            ci.cancel();
            return;
        }
        MercurizerCapabilities caps = MercurizerCapabilities.getCached();
        if (MercurizerIGpuWarningScreen.shouldShow(caps)) {
            mc.setScreen(new MercurizerIGpuWarningScreen((Screen) (Object) this, caps != null));
            ci.cancel();
        }
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void addMercurizerButton(CallbackInfo ci) {
        addRenderableWidget(MercurizerMenuButton.create((Screen) (Object) this));
    }
}
