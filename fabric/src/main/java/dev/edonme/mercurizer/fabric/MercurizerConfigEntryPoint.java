package dev.edonme.mercurizer.fabric;

import dev.edonme.mercurizer.client.MercurizerFeatureScreen;
import net.caffeinemc.mods.sodium.api.config.ConfigEntryPoint;
import net.caffeinemc.mods.sodium.api.config.structure.ConfigBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

public class MercurizerConfigEntryPoint implements ConfigEntryPoint {
    @Override
    public void registerConfigLate(ConfigBuilder builder) {
        builder.registerModOptions("mercurizer")
                .setName("Mercurizer")
                .setIcon(ResourceLocation.fromNamespaceAndPath("mercurizer", "textures/gui/config-icon.png"))
                .addPage(builder.createExternalPage()
                        .setName(Component.translatable("mercurizer.settings"))
                        .setScreenConsumer(parent -> Minecraft.getInstance().setScreen(new MercurizerFeatureScreen(parent))));
    }
}
