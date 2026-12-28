package dev.edonme.mercurizer.fabric;

import dev.edonme.mercurizer.client.MercurizerConfigIcon;
import dev.edonme.mercurizer.client.MercurizerFeatureScreen;
import net.caffeinemc.mods.sodium.api.config.ConfigEntryPoint;
import net.caffeinemc.mods.sodium.api.config.structure.ConfigBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public class MercurizerConfigEntryPoint implements ConfigEntryPoint {
    @Override
    public void registerConfigLate(ConfigBuilder builder) {
        builder.registerModOptions("mercurizer")
                .setName("Mercurizer")
                .setIcon(MercurizerConfigIcon.ID)
                .addPage(builder.createExternalPage()
                        .setName(Component.translatable("mercurizer.settings"))
                        .setScreenConsumer(parent -> Minecraft.getInstance().setScreenAndShow(new MercurizerFeatureScreen(parent))));
    }
}
