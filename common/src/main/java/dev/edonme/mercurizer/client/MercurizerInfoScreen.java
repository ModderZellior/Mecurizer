package dev.edonme.mercurizer.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

public class MercurizerInfoScreen extends Screen {
    private final Screen returnScreen;

    public MercurizerInfoScreen(Screen returnScreen) {
        super(Component.translatable("mercurizer.info.title"));
        this.returnScreen = returnScreen;
    }

    @Override
    protected void init() {
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
                .bounds(this.width / 2 - 100, this.height - 28, 200, 20)
                .build());
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.renderBackground(graphics, mouseX, mouseY, delta);
        graphics.fill(0, 0, this.width, this.height, 0xA0101010);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);

        graphics.drawCenteredString(this.font, this.title, this.width / 2, 12, 0xFFFFFF55);

        List<Component> lines = buildLines();
        int columnWidth = this.width - 40;
        boolean twoColumns = 30 + heightOf(lines, columnWidth) > this.height - 36;
        if (twoColumns) columnWidth = this.width / 2 - 30;
        int x = 20;
        int y = 30;
        for (Component line : lines) {
            if (twoColumns && line.equals(heading("tuning"))) {
                x = this.width / 2 + 10;
                y = 30;
            }
            if (line == CommonComponents.EMPTY) {
                y += 4;
                continue;
            }
            for (FormattedCharSequence part : this.font.split(line, columnWidth)) {
                graphics.drawString(this.font, part, x, y, 0xFFFFFFFF);
                y += 10;
            }
        }
    }

    private int heightOf(List<Component> lines, int columnWidth) {
        int height = 0;
        for (Component line : lines) height += line == CommonComponents.EMPTY ? 4 : this.font.split(line, columnWidth).size() * 10;
        return height;
    }

    private static List<Component> buildLines() {
        List<Component> lines = new ArrayList<>();
        lines.add(heading("hardware"));
        lines.addAll(MercurizerSystemInfo.hardware());
        lines.add(CommonComponents.EMPTY);
        lines.add(heading("benchmark"));
        lines.addAll(MercurizerSystemInfo.benchmark());
        lines.add(CommonComponents.EMPTY);
        lines.add(heading("tuning"));
        lines.addAll(MercurizerSystemInfo.tuning());
        lines.add(CommonComponents.EMPTY);
        lines.add(heading("status"));
        lines.addAll(MercurizerSystemInfo.status());
        return lines;
    }

    private static Component heading(String group) {
        return Component.translatable("mercurizer.info.group." + group).withStyle(ChatFormatting.GRAY);
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(this.returnScreen);
    }
}
