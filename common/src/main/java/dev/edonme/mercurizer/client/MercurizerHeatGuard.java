package dev.edonme.mercurizer.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class MercurizerHeatGuard {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mercurizer");

    private static final Path ZONES = Path.of("/sys/class/thermal");
    private static final Path BATTERY = Path.of("/sys/class/power_supply/battery/temp");
    private static final Pattern CHIP = Pattern.compile("(?i).*(cpu|gpu|soc|mali|tsens|big|little|core).*");
    private static final long INTERVAL_NS = 5_000_000_000L;

    private static final double BATTERY_WARM = 42, BATTERY_HOT = 45, BATTERY_COOL = 39;
    private static final double CHIP_WARM = 80, CHIP_HOT = 88, CHIP_COOL = 72;
    private static final int WARM_CAP = 45, HOT_CAP = 30;

    private static List<Path> chipZones;
    private static boolean batteryReadable;
    private static long lastSample;
    private static int cap;
    private static double battery = -1, chip = -1;
    private static int holds;

    private MercurizerHeatGuard() {
    }

    public static boolean enabled() {
        Boolean configured = MercurizerConfig.get().heatGuard;
        return configured != null && configured;
    }

    public static int cap() {
        return cap;
    }

    public static void tick() {
        long now = System.nanoTime();
        if (lastSample != 0 && now - lastSample < INTERVAL_NS) return;
        lastSample = now;
        if (!enabled() || !MercurizerMobile.isMobile() || MercurizerRuntimePolicy.isTestRunning()) {
            cap = 0;
            return;
        }
        if (chipZones == null) findSensors();
        chip = -1;
        for (Path zone : chipZones) chip = Math.max(chip, read(zone.resolve("temp"), 1000));
        battery = batteryReadable ? read(BATTERY, 10) : -1;

        int next = cap;
        if (battery >= BATTERY_HOT || chip >= CHIP_HOT) next = HOT_CAP;
        else if (battery >= BATTERY_WARM || chip >= CHIP_WARM) next = cap == HOT_CAP ? HOT_CAP : WARM_CAP;
        else if ((battery < 0 || battery < BATTERY_COOL) && (chip < 0 || chip < CHIP_COOL)) next = 0;
        if (next != cap) {
            if (next > 0 && cap == 0) holds++;
            cap = next;
            LOGGER.info("[Mercurizer] Heat guard: {} ({})", cap == 0 ? "cooled down, no cap" : "holding " + cap + " FPS", temperatures());
        }
    }

    static String describe() {
        if (!enabled()) return "off";
        if (!MercurizerMobile.isMobile()) return "on, not a phone";
        if (chipZones != null && chipZones.isEmpty() && !batteryReadable) return "on, no readable sensor";
        return (cap == 0 ? "no cap" : "holding " + cap + " FPS") + ", " + holds + " times, " + temperatures();
    }

    private static String temperatures() {
        StringBuilder sb = new StringBuilder();
        if (battery > 0) sb.append(String.format(Locale.ROOT, "battery %.1f C", battery));
        if (chip > 0) sb.append(sb.isEmpty() ? "" : ", ").append(String.format(Locale.ROOT, "chip %.0f C", chip));
        return sb.isEmpty() ? "no reading" : sb.toString();
    }

    private static void findSensors() {
        chipZones = new ArrayList<>();
        if (Files.isDirectory(ZONES)) {
            try (Stream<Path> zones = Files.list(ZONES)) {
                zones.filter(z -> z.getFileName().toString().startsWith("thermal_zone")).forEach(z -> {
                    try {
                        String type = Files.readString(z.resolve("type"), StandardCharsets.US_ASCII).trim();
                        if (CHIP.matcher(type).matches() && read(z.resolve("temp"), 1000) > 0) chipZones.add(z);
                    } catch (IOException | RuntimeException ignored) {
                    }
                });
            } catch (IOException | RuntimeException ignored) {
            }
        }
        batteryReadable = read(BATTERY, 10) > 0;
    }

    private static double read(Path file, double divisor) {
        try {
            long raw = Long.parseLong(Files.readString(file, StandardCharsets.US_ASCII).trim());
            double value = divisor == 1000 && raw < 1000 ? raw : raw / divisor;
            return value > 5 && value < 150 ? value : -1;
        } catch (IOException | RuntimeException e) {
            return -1;
        }
    }
}
