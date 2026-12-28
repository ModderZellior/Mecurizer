package dev.edonme.mercurizer.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.io.File;

public class MercurizerIGpuWarningScreen extends Screen {
    private static boolean shownThisSession = false;
    private static final String FLAG_FILE = "mercurizer/no-dgpu.flag";

    private final Screen returnScreen;
    private final String[] lines;

    public MercurizerIGpuWarningScreen(Screen returnScreen, boolean detected) {
        super(Component.translatable(detected ? "mercurizer.gpu_warning.title" : "mercurizer.gpu_warning.title_unknown"));
        this.returnScreen = returnScreen;
        String platform = switch (MercurizerCapabilities.getOsPlatform()) {
            case "windows" -> "windows";
            case "mac" -> "mac";
            default -> "linux";
        };
        this.lines = I18n.get("mercurizer.gpu_warning." + (detected ? platform : "unknown")).split("\n");
    }

    public static boolean shouldShow(MercurizerCapabilities caps, MercurizerVulkanDeviceInfo vulkanInfo) {
        if (shownThisSession) return false;
        if (isNoDgpuFlagged()) return false;
        if (MercurizerMobile.isMobile()) return false;
        if (caps != null) return caps.isIntegratedGpu();
        if (vulkanInfo != null) return vulkanInfo.isIntegrated;
        return true;
    }

    public static boolean shouldShow(MercurizerCapabilities caps) {
        return shouldShow(caps, null);
    }

    private static boolean isNoDgpuFlagged() {
        return new File(Minecraft.getInstance().gameDirectory, FLAG_FILE).exists();
    }

    private static void writeNoDgpuFlag() {
        try {
            File f = new File(Minecraft.getInstance().gameDirectory, FLAG_FILE);
            f.getParentFile().mkdirs();
            f.createNewFile();
        } catch (Exception ignored) {}
    }

    @Override
    protected void init() {
        int btnY = this.height / 2 + 50;
        int centerX = this.width / 2;
        this.addRenderableWidget(Button.builder(
                Component.translatable("mercurizer.gpu_warning.confirm"),
                btn -> this.onClose())
                .bounds(centerX - 105, btnY, 100, 20)
                .build());
        this.addRenderableWidget(Button.builder(
                Component.translatable("mercurizer.gpu_warning.no_dgpu"),
                btn -> {
                    writeNoDgpuFlag();
                    this.onClose();
                })
                .bounds(centerX + 5, btnY, 100, 20)
                .build());
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, this.width, this.height, 0xFF000000);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);

        graphics.centeredText(this.font, this.title.getString(), this.width / 2, 30, 0xFFFFFF55);
        int textY = this.height / 2 - 30;
        for (String line : lines) {
            graphics.centeredText(this.font, line, this.width / 2, textY, 0xFFFFFFFF);
            textY += 12;
        }
    }

    @Override
    public void onClose() {
        shownThisSession = true;
        this.minecraft.setScreenAndShow(this.returnScreen);
    }
}
