package dev.edonme.mercurizer.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.client.GraphicsPreset;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class MercurizerSavedSettings {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mercurizer");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private MercurizerSavedSettings() {
    }

    record Choice<T>(String key, OptionInstance<T> option, T value) {
        boolean isOpen() {
            return !this.option.get().equals(this.value);
        }

        private void use(JsonObject saved) {
            JsonObject entry = saved.has(this.key) ? saved.getAsJsonObject(this.key) : new JsonObject();
            if (!entry.has("before")) entry.add("before", read(this.option));
            this.option.set(this.value);
            entry.add("after", read(this.option));
            saved.add(this.key, entry);
        }
    }

    static void use(List<Choice<?>> choices) {
        Minecraft mc = Minecraft.getInstance();
        JsonObject saved = load();
        if (mc.options.graphicsPreset().get() != GraphicsPreset.CUSTOM) saved.add("preset", read(mc.options.graphicsPreset()));
        for (Choice<?> choice : choices) choice.use(saved);
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), GSON.toJson(saved));
            finish(mc, saved);
        } catch (IOException e) {
            LOGGER.warn("[Mercurizer] Could not save the old settings, putting them back: {}", e.getMessage());
            putBack(mc, saved);
        }
    }

    static boolean canUndo() {
        return Files.exists(file());
    }

    static void undo() {
        putBack(Minecraft.getInstance(), load());
        try {
            Files.deleteIfExists(file());
        } catch (IOException e) {
            LOGGER.warn("[Mercurizer] Could not remove {}: {}", file(), e.getMessage());
        }
    }

    private static void putBack(Minecraft mc, JsonObject saved) {
        boolean untouched = true;
        for (Map.Entry<String, OptionInstance<?>> option : options(mc.options).entrySet()) {
            if (!saved.has(option.getKey())) continue;
            JsonObject entry = saved.getAsJsonObject(option.getKey());
            if (read(option.getValue()).equals(entry.get("after"))) write(option.getValue(), entry.get("before"));
            else untouched = false;
        }
        if (untouched && saved.has("preset")) write(mc.options.graphicsPreset(), saved.get("preset"));
        finish(mc, saved);
    }

    private static void finish(Minecraft mc, JsonObject saved) {
        mc.options.save();
        if (saved.has("transparency")) MercurizerTrial.rebuildChunks(mc);
    }

    private static Map<String, OptionInstance<?>> options(Options options) {
        Map<String, OptionInstance<?>> byKey = new LinkedHashMap<>();
        byKey.put("renderDistance", options.renderDistance());
        byKey.put("clouds", options.cloudStatus());
        byKey.put("transparency", options.improvedTransparency());
        byKey.put("entityShadows", options.entityShadows());
        byKey.put("entityDistance", options.entityDistanceScaling());
        return byKey;
    }

    private static <T> JsonElement read(OptionInstance<T> option) {
        return option.codec().encodeStart(JsonOps.INSTANCE, option.get()).getOrThrow();
    }

    private static <T> void write(OptionInstance<T> option, JsonElement value) {
        option.codec().parse(JsonOps.INSTANCE, value).result().ifPresent(option::set);
    }

    private static Path file() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("mercurizer/settings-before.json");
    }

    private static JsonObject load() {
        if (!canUndo()) return new JsonObject();
        try {
            JsonObject saved = GSON.fromJson(Files.readString(file()), JsonObject.class);
            return saved != null ? saved : new JsonObject();
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[Mercurizer] Could not read the old settings: {}", e.getMessage());
            return new JsonObject();
        }
    }
}
