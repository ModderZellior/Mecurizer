package dev.edonme.mercurizer.mixin.addon;

import dev.edonme.mercurizer.client.MercurizerBenchmarkController;
import dev.edonme.mercurizer.client.MercurizerBenchmarkScreen;
import dev.edonme.mercurizer.client.MercurizerCapabilities;
import dev.edonme.mercurizer.client.MercurizerIGpuWarningScreen;
import dev.edonme.mercurizer.client.MercurizerVulkanDeviceInfo;
import dev.edonme.mercurizer.client.MercurizerVulkanProbe;
import dev.edonme.mercurizer.client.MercurizerMenuButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TitleScreen.class)
public abstract class MercurizerTitleScreenMixin extends Screen {
    protected MercurizerTitleScreenMixin() { super(null); }

    @Unique
    private boolean mercurizer$screensChecked;

    @Inject(method = "tick", at = @At("HEAD"))
    private void checkScreens(CallbackInfo ci) {
        if (this.mercurizer$screensChecked) return;
        this.mercurizer$screensChecked = true;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != (Object) this) return;
        if (MercurizerBenchmarkController.shouldShowBenchmarkScreen(mc)) {
            mc.setScreenAndShow(new MercurizerBenchmarkScreen((Screen) (Object) this));
            return;
        }
        MercurizerCapabilities caps = MercurizerCapabilities.getCached();
        MercurizerVulkanDeviceInfo vkInfo = caps == null ? MercurizerVulkanProbe.probe() : null;
        if (MercurizerIGpuWarningScreen.shouldShow(caps, vkInfo)) {
            mc.setScreenAndShow(new MercurizerIGpuWarningScreen((Screen) (Object) this, caps != null || vkInfo != null));
        }
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void addMercurizerButton(CallbackInfo ci) {
        addRenderableWidget(MercurizerMenuButton.create((Screen) (Object) this));
    }
}
