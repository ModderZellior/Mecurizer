package net.caffeinemc.mods.sodium.client;

import net.caffeinemc.mods.sodium.client.mesh.MercurizerMeshing;
import net.caffeinemc.mods.sodium.client.mesh.MergeShaderPatch;
import net.caffeinemc.mods.sodium.client.mesh.MeshingDial;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Everything about the machine, the drivers and Mercurizer's own decisions that a test report needs, so a problem
 * on hardware nobody here has (a phone, an old laptop) can be understood from the report alone.
 */
public final class MercurizerReportInfo {
    // launcher and translation layer settings, only these names so no paths or user names end up in a report
    private static final String[] LAUNCHER_ENV = {
            "POJAV_RENDERER", "LIBGL_ES", "LIBGL_GL", "LIBGL_NORMALIZE", "MESA_GL_VERSION_OVERRIDE",
            "MESA_GLSL_VERSION_OVERRIDE", "GALLIUM_DRIVER", "MG_DIR_PATH", "LTW_ENABLED"
    };

    private MercurizerReportInfo() {}

    public static List<String> lines() {
        List<String> out = new ArrayList<>();
        Minecraft mc = Minecraft.getInstance();
        Runtime rt = Runtime.getRuntime();

        out.add("Versions: Mercurizer " + modVersion("mercurizer") + ", Sodium " + modVersion("sodium")
                + ", Minecraft " + modVersion("minecraft") + ", Fabric Loader " + modVersion("fabricloader"));
        out.add("Other mods: " + otherMods());
        out.add(String.format(Locale.ROOT, "System: %s %s (%s), Java %s %s, %d CPU threads",
                System.getProperty("os.name"), System.getProperty("os.version"), System.getProperty("os.arch"),
                System.getProperty("java.vendor"), System.getProperty("java.version"), rt.availableProcessors()));
        out.add(String.format(Locale.ROOT, "Memory: max %d MB, allocated %d MB, used %d MB, GC %s",
                rt.maxMemory() >> 20, rt.totalMemory() >> 20, (rt.totalMemory() - rt.freeMemory()) >> 20,
                ManagementFactory.getGarbageCollectorMXBeans().stream().map(GarbageCollectorMXBean::getName).collect(Collectors.joining(" + "))));

        String mobile = MercurizerMobile.describe();
        out.add("Phone: " + (mobile != null ? mobile : "no") + launcherEnv());

        MercurizerCapabilities caps = MercurizerCapabilities.getCached();
        if (caps != null) {
            out.add("GPU: " + caps.renderer + " | vendor " + caps.vendor + " | " + (caps.isIntegratedGpu() ? "integrated" : "dedicated"));
            out.add("OpenGL: " + caps.version + " | GLSL " + safeString(GL20.GL_SHADING_LANGUAGE_VERSION)
                    + " | VRAM " + (caps.totalVramMb > 0 ? caps.totalVramMb + " MB" : "unknown"));
            out.add(String.format(Locale.ROOT, "GPU features: timer queries %s, fences %s, buffer storage %s, multi draw indirect %s, DSA %s, max texture %d",
                    yes(caps.hasTimerQuery), yes(caps.hasSyncObjects), yes(caps.hasBufferStorage), yes(caps.hasMultiDrawIndirect),
                    yes(caps.hasDirectStateAccess), caps.maxTextureSize));
        } else {
            MercurizerVulkanDeviceInfo vk = MercurizerVulkanProbe.probe();
            out.add(vk != null ? "GPU: " + vk.deviceName + " | Vulkan | " + (vk.isIntegrated ? "integrated" : "dedicated")
                    : "GPU: no OpenGL information and no Vulkan device found");
        }

        MercurizerBenchmarkResult b = MercurizerTuning.getLatestRaw();
        if (b != null) {
            out.add(String.format(Locale.ROOT, "Benchmark: upload %.0f/%.0f MB/s, round trip %.0f us, CPU score %.0f, chunk building %.2f/%.2f sections/ms, "
                            + "fill %.1f Mpx/ms, triangles %.0f/ms at %dx%d, CoV %.0f%%%s",
                    b.bufferUploadBandwidthMBps, b.smallBufferUploadBandwidthMBps, b.smallBufferRoundTripNs / 1000.0, b.cpuThroughputMOpsPerSec,
                    b.cpuSingleSectionsPerMs, b.cpuMultiSectionsPerMs, b.fillMPixelsPerMs, b.trianglesPerMs,
                    b.benchmarkWidth, b.benchmarkHeight, b.benchmarkConfidenceScore * 100, b.isLowConfidence ? " (low confidence)" : ""));
        } else {
            out.add("Benchmark: none stored");
        }

        long threshold = MercurizerTuning.getTextureAnimThresholdNs();
        out.add(String.format(Locale.ROOT, "Mercurizer: upload share %.1f%% (now %.1f%%), min budget %.2f ms (now %.2f ms), texture animation limit %s, "
                        + "chunk threads %d, safe staging path %s, comparing against Sodium alone: %s",
                MercurizerTuning.getBaseUploadFraction() * 100, MercurizerTuning.getUploadFraction() * 100,
                MercurizerTuning.getBaseMinUploadBudgetNs() / 1e6, MercurizerTuning.getMinUploadBudgetNs() / 1e6,
                threshold == Long.MAX_VALUE ? "off" : threshold / 1_000_000 + " ms",
                MercurizerRuntimePolicy.getDefaultChunkWorkerCount(), yes(MercurizerRuntimePolicy.preferSafeStagingPath()),
                yes(MercurizerRuntimePolicy.isStockSodium())));
        out.add(String.format(Locale.ROOT, "Meshing: on %s, recommended %s, shaders patched %s, shader patch allowed %s",
                yes(MercurizerMeshing.isEnabled()), yes(MercurizerMeshing.isRecommended()), yes(MergeShaderPatch.patched()),
                yes(MercurizerMobile.isShaderPatchAllowed())));
        out.add("Meshing dial: " + MeshingDial.describe());

        out.add("Sodium options: " + sodiumOptions());
        out.add(String.format(Locale.ROOT, "Game options: %dx%d, render distance %d, simulation distance %d, improved transparency %s, max fps %d, vsync %s, gui scale %d",
                mc.getWindow().getWidth(), mc.getWindow().getHeight(), mc.options.renderDistance().get(), mc.options.simulationDistance().get(),
                yes(mc.options.improvedTransparency().get()), mc.options.framerateLimit().get(), yes(mc.options.enableVsync().get()), mc.options.guiScale().get()));
        return out;
    }

    /**
     * @return collections and milliseconds spent collecting since the start, to subtract between two points
     */
    public static long[] gcTotals() {
        long count = 0, ms = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            count += Math.max(0, gc.getCollectionCount());
            ms += Math.max(0, gc.getCollectionTime());
        }
        return new long[]{count, ms};
    }

    /**
     * @return bytes allocated so far by each live thread, by thread id, or an empty map where the JVM can't tell
     */
    public static Map<Long, Long> allocationByThread() {
        Map<Long, Long> out = new HashMap<>();
        try {
            if (!(ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean bean)) return out;
            long[] ids = bean.getAllThreadIds();
            long[] bytes = bean.getThreadAllocatedBytes(ids);
            for (int i = 0; i < ids.length; i++) {
                if (bytes[i] >= 0) out.put(ids[i], bytes[i]);
            }
        } catch (RuntimeException | LinkageError ignored) {
        }
        return out;
    }

    /**
     * Which kinds of threads allocated how much since {@code start}, biggest first, so a report shows whether the
     * garbage comes from the render thread, chunk building, the integrated server or networking.
     */
    public static String allocationSince(Map<Long, Long> start, double seconds) {
        Map<Long, Long> now = allocationByThread();
        if (now.isEmpty() || seconds <= 0) return "unknown";
        Map<Long, String> names = new HashMap<>();
        for (ThreadInfo info : ManagementFactory.getThreadMXBean().getThreadInfo(now.keySet().stream().mapToLong(Long::longValue).toArray())) {
            if (info != null) names.put(info.getThreadId(), info.getThreadName());
        }
        Map<String, Long> byKind = new HashMap<>();
        for (Map.Entry<Long, Long> e : now.entrySet()) {
            long diff = e.getValue() - start.getOrDefault(e.getKey(), 0L);
            if (diff <= 0) continue;
            // numbered pool threads count together
            String kind = names.getOrDefault(e.getKey(), "?").replaceAll("[-# ]*\\d+$", "");
            byKind.merge(kind, diff, Long::sum);
        }
        return byKind.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(5)
                .map(e -> String.format(Locale.ROOT, "%s %.0f", e.getKey(), e.getValue() / 1048576.0 / seconds))
                .collect(Collectors.joining(", ")) + " MB/s";
    }

    /**
     * Sodium renames and moves its options between versions, so the performance and advanced groups are listed by
     * their field names instead of naming each one.
     */
    private static String sodiumOptions() {
        try {
            Object options = SodiumClientMod.options();
            StringBuilder sb = new StringBuilder();
            for (String group : new String[]{"performance", "advanced"}) {
                Object value = options.getClass().getField(group).get(options);
                for (Field field : value.getClass().getFields()) {
                    if (Modifier.isStatic(field.getModifiers())) continue;
                    if (sb.length() > 0) sb.append(", ");
                    sb.append(field.getName()).append(' ').append(field.get(value));
                }
            }
            return sb.toString();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "unknown";
        }
    }

    private static String modVersion(String id) {
        return FabricLoader.getInstance().getModContainer(id)
                .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("missing");
    }

    private static String otherMods() {
        String list = FabricLoader.getInstance().getAllMods().stream()
                .map(ModContainer::getMetadata)
                .filter(m -> !m.getId().startsWith("fabric") && !m.getId().equals("java") && !m.getId().equals("minecraft")
                        && !m.getId().equals("mercurizer") && !m.getId().equals("sodium") && !m.getId().equals("mixinextras"))
                .map(m -> m.getId() + " " + m.getVersion().getFriendlyString())
                .sorted()
                .collect(Collectors.joining(", "));
        return list.isEmpty() ? "none" : list;
    }

    private static String launcherEnv() {
        StringBuilder sb = new StringBuilder();
        for (String name : LAUNCHER_ENV) {
            String value = System.getenv(name);
            if (value != null) sb.append(", ").append(name).append('=').append(value);
        }
        return sb.toString();
    }

    private static String safeString(int name) {
        try {
            String s = GL11.glGetString(name);
            return s != null ? s : "unknown";
        } catch (RuntimeException e) {
            return "unknown";
        }
    }

    private static String yes(boolean value) {
        return value ? "yes" : "no";
    }
}
