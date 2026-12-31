package dev.edonme.mercurizer.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.List;

public class MercurizerCostScreen extends Screen {
    private final Screen returnScreen;

    public MercurizerCostScreen(Screen returnScreen) {
        super(Component.translatable("mercurizer.options.costs"));
        this.returnScreen = returnScreen;
    }

    static boolean hasSomethingToShow() {
        return !MercurizerCostFinder.choices().isEmpty() || MercurizerSavedSettings.canUndo();
    }

    @Override
    protected void init() {
        int width = Math.min(120, (this.width - 35) / 4);
        int x = this.width / 2 - (width * 4 + 15) / 2;
        addButton(x, width, "use", !MercurizerCostFinder.choices().isEmpty(), () -> {
            MercurizerSavedSettings.use(MercurizerCostFinder.choices());
            rebuildWidgets();
        });
        addButton(x + width + 5, width, "undo", MercurizerSavedSettings.canUndo(), () -> {
            MercurizerSavedSettings.undo();
            rebuildWidgets();
        });
        addButton(x + (width + 5) * 2, width, "again", this.minecraft.level != null, () -> {
            this.minecraft.setScreen(null);
            MercurizerTrial.start(new MercurizerCostFinder());
        });
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
                .bounds(x + (width + 5) * 3, this.height - 28, width, 20)
                .build());
    }

    private void addButton(int x, int width, String key, boolean active, Runnable action) {
        Button button = Button.builder(Component.translatable("mercurizer.costs." + key), pressed -> action.run())
                .tooltip(Tooltip.create(Component.translatable("mercurizer.costs." + key + ".tooltip")))
                .bounds(x, this.height - 28, width, 20)
                .build();
        button.active = active;
        addRenderableWidget(button);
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
        List<Component> lines = MercurizerCostFinder.choices().isEmpty() && MercurizerSavedSettings.canUndo()
                ? List.of(Component.translatable("mercurizer.costs.in_use")) : MercurizerCostFinder.lastResult();
        int y = 40;
        for (Component line : lines) {
            graphics.drawCenteredString(this.font, line, this.width / 2, y, 0xFFFFFFFF);
            y += 14;
        }
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(this.returnScreen);
    }
}
