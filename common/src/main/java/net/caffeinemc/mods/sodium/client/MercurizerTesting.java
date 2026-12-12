package net.caffeinemc.mods.sodium.client;

import net.fabricmc.loader.api.FabricLoader;

public final class MercurizerTesting {
    private static final boolean TEST_BUILD = FabricLoader.getInstance().getModContainer("mercurizer")
            .map(mod -> mod.getMetadata().getVersion().getFriendlyString().contains("test"))
            .orElse(false);

    private MercurizerTesting() {}

    public static boolean toolsVisible() {
        return TEST_BUILD;
    }
}
