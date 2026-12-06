package net.caffeinemc.mods.sodium.client;

import net.fabricmc.loader.api.FabricLoader;

/**
 * The automatic test and the report recorder are for people testing pre-release builds. They only show up when
 * the mod version says so, so a normal release never offers a button that makes a test world.
 */
public final class MercurizerTesting {
    private static final boolean TEST_BUILD = FabricLoader.getInstance().getModContainer("mercurizer")
            .map(mod -> mod.getMetadata().getVersion().getFriendlyString().contains("test"))
            .orElse(false);

    private MercurizerTesting() {}

    public static boolean toolsVisible() {
        return TEST_BUILD;
    }
}
