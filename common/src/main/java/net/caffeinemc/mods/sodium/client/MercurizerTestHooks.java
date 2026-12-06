package net.caffeinemc.mods.sodium.client;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.util.function.Consumer;

/**
 * The automatic test and the version comparison only ship in test builds. Release builds leave
 * {@code MercurizerTestTools} out, then every call here does nothing and their buttons don't show up.
 */
public final class MercurizerTestHooks {
    interface Tools {
        void onFrame(long frameNs);

        void onTick();

        void addMenuButtons(Screen returnScreen, int centerX, int y, Consumer<Button> add);

        void addStopButton(int x, int y, Runnable refresh, Consumer<Button> add);
    }

    private static final Tools TOOLS = load();

    private MercurizerTestHooks() {
    }

    private static Tools load() {
        try {
            return (Tools) Class.forName("net.caffeinemc.mods.sodium.client.MercurizerTestTools")
                    .getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException | LinkageError e) {
            return null;
        }
    }

    public static void onFrame(long frameNs) {
        if (TOOLS != null) TOOLS.onFrame(frameNs);
    }

    public static void onTick() {
        if (TOOLS != null) TOOLS.onTick();
    }

    public static void addMenuButtons(Screen returnScreen, int centerX, int y, Consumer<Button> add) {
        if (TOOLS != null) TOOLS.addMenuButtons(returnScreen, centerX, y, add);
    }

    public static void addStopButton(int x, int y, Runnable refresh, Consumer<Button> add) {
        if (TOOLS != null) TOOLS.addStopButton(x, y, refresh, add);
    }
}
