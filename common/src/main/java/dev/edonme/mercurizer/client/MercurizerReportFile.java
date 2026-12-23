package dev.edonme.mercurizer.client;

import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public final class MercurizerReportFile {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mercurizer");

    private MercurizerReportFile() {
    }

    public static String save() {
        String name = "report-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + ".txt";
        Path folder = Minecraft.getInstance().gameDirectory.toPath().resolve("mercurizer");
        try {
            Files.createDirectories(folder);
            Files.write(folder.resolve(name), MercurizerReportInfo.lines(), StandardCharsets.UTF_8);
            LOGGER.info("[Mercurizer] Report saved to {}", folder.resolve(name));
            return "mercurizer/" + name;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[Mercurizer] Couldn't save the report", e);
            return null;
        }
    }
}
