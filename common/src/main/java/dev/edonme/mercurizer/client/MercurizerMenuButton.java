package dev.edonme.mercurizer.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.List;

public final class MercurizerMenuButton {
    private MercurizerMenuButton() {
    }

    public static SpriteIconButton create(Screen screen) {
        SpriteIconButton button = SpriteIconButton.builder(Component.translatable("mercurizer.button"),
                        b -> Minecraft.getInstance().setScreenAndShow(new MercurizerFeatureScreen(screen)), true)
                .sprite(Identifier.fromNamespaceAndPath("mercurizer", "icon/mercurizer"), 15, 15)
                .size(20, 20)
                .tooltip(Component.translatable("mercurizer.options.title"))
                .build();
        List<AbstractWidget> icons = widgets(screen, 20);
        List<AbstractWidget> row = icons.isEmpty() ? widgets(screen, 98) : icons;
        int y = icons.isEmpty()
                ? row.stream().mapToInt(AbstractWidget::getY).max().orElse(screen.height / 4 + 48)
                : icons.getFirst().getY();
        int x = row.stream().filter(w -> w.getY() == y).mapToInt(AbstractWidget::getX).min().orElse(screen.width / 2 - 84);
        button.setPosition(x - 24, y);
        return button;
    }

    private static List<AbstractWidget> widgets(Screen screen, int width) {
        return screen.children().stream()
                .filter(c -> c instanceof AbstractWidget w && w.getWidth() == width && w.getHeight() == 20)
                .map(c -> (AbstractWidget) c)
                .toList();
    }
}
