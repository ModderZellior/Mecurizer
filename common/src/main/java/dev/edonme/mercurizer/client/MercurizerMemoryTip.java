package dev.edonme.mercurizer.client;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.lang.management.ManagementFactory;

public final class MercurizerMemoryTip {
    private static final String ZGC = Runtime.version().feature() >= 25
            ? "-XX:+UseZGC -XX:+UseCompactObjectHeaders" : "-XX:+UseZGC -XX:+ZGenerational";
    private static final int MIN_STUTTERS = 3;
    private static final int MIN_JAVA = 21;
    private static final long MIN_HEAP_MB = 4000;
    private static final long MIN_RAM_MB = 15000;
    private static final long MIN_FREE_RAM_MB = 4000;
    private static final long WINDOW_NS = 60_000_000_000L;
    private static final double NEARLY_FULL = 0.8;
    private static final int MIN_HEAP_GB = 2, MAX_HEAP_GB = 8;

    private static long windowStart;
    private static long leastUsed = Long.MAX_VALUE;
    private static boolean nearlyFull;

    private MercurizerMemoryTip() {}

    public static void onFrame() {
        if (nearlyFull) return;
        Runtime runtime = Runtime.getRuntime();
        long now = System.nanoTime();
        leastUsed = Math.min(leastUsed, runtime.totalMemory() - runtime.freeMemory());
        if (windowStart != 0 && now - windowStart < WINDOW_NS) return;
        if (windowStart != 0) nearlyFull = leastUsed > runtime.maxMemory() * NEARLY_FULL;
        windowStart = now;
        leastUsed = Long.MAX_VALUE;
    }

    public static boolean applies() {
        return !MercurizerMobile.isMobile() && (needsMoreMemory() || needsZgc());
    }

    public static String arguments() {
        return needsMoreMemory() ? "-Xmx" + betterHeapGb() + "G" : ZGC;
    }

    public static Component explanation() {
        if (needsMoreMemory()) {
            return Component.translatable("mercurizer.options.memory_tip.more", heapMb(), betterHeapGb(), arguments());
        }
        MutableComponent text = Component.translatable("mercurizer.options.memory_tip.tooltip",
                MercurizerStutterAnalyzer.getCount(MercurizerStutterAnalyzer.Cause.GC));
        String g1 = "-XX:+UseG1GC";
        if (ManagementFactory.getRuntimeMXBean().getInputArguments().contains(g1)) {
            text.append("\n").append(Component.translatable("mercurizer.options.memory_tip.replace", g1));
        }
        return text;
    }

    private static boolean needsMoreMemory() {
        return nearlyFull && betterHeapGb() * 1024 > heapMb() + 512;
    }

    private static long betterHeapGb() {
        long wanted = Math.max(MIN_HEAP_GB, Math.round(heapMb() * 1.5 / 1024));
        return Math.min(Math.min(wanted, MAX_HEAP_GB), Math.round(ramMb() / 1024.0) / 2);
    }

    private static boolean needsZgc() {
        if (nearlyFull || MercurizerStutterAnalyzer.getCount(MercurizerStutterAnalyzer.Cause.GC) < MIN_STUTTERS) return false;
        return Runtime.version().feature() >= MIN_JAVA && usesG1() && hasRoomForZgc() && hasDedicatedGpu();
    }

    private static boolean usesG1() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream().anyMatch(bean -> bean.getName().startsWith("G1"));
    }

    private static boolean hasRoomForZgc() {
        return heapMb() >= MIN_HEAP_MB && ramMb() >= MIN_RAM_MB && system() != null && system().getFreeMemorySize() >> 20 >= MIN_FREE_RAM_MB;
    }

    private static boolean hasDedicatedGpu() {
        MercurizerCapabilities caps = MercurizerCapabilities.probeAndCache();
        if (caps != null) return !caps.isIntegratedGpu();
        MercurizerVulkanDeviceInfo device = MercurizerVulkanProbe.probe();
        return device != null && !device.isIntegrated;
    }

    private static long heapMb() {
        return Runtime.getRuntime().maxMemory() >> 20;
    }

    private static long ramMb() {
        return system() == null ? 0 : system().getTotalMemorySize() >> 20;
    }

    private static com.sun.management.OperatingSystemMXBean system() {
        return ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os ? os : null;
    }
}
