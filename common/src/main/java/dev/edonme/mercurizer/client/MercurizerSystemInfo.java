package dev.edonme.mercurizer.client;

import dev.edonme.mercurizer.client.mesh.MercurizerMeshing;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.List;

public final class MercurizerSystemInfo {
    private MercurizerSystemInfo() {
    }

    public static List<Component> hardware() {
        List<Component> lines = new ArrayList<>();
        String mobile = MercurizerMobile.describe();
        if (mobile != null) lines.add(Component.translatable("mercurizer.info.device", mobile));
        MercurizerCapabilities caps = MercurizerCapabilities.probeAndCache();
        if (caps != null) {
            lines.add(Component.translatable("mercurizer.info.gpu", caps.renderer));
            lines.add(Component.translatable("mercurizer.info.vendor", caps.vendor));
            lines.add(Component.translatable("mercurizer.info.driver", caps.version));
            if (caps.totalVramMb > 0) lines.add(Component.translatable("mercurizer.info.vram", caps.totalVramMb));
            lines.add(type(caps.isIntegratedGpu()));
            return lines;
        }
        MercurizerVulkanDeviceInfo device = MercurizerVulkanProbe.probe();
        if (device != null) lines.add(Component.translatable("mercurizer.info.gpu", device.deviceName));
        lines.add(Component.translatable("mercurizer.info.vulkan"));
        if (device == null) {
            lines.add(Component.translatable("mercurizer.info.no_gpu"));
            return lines;
        }
        if (device.vramMb > 0) lines.add(Component.translatable("mercurizer.info.vram", device.vramMb));
        lines.add(type(device.isIntegrated));
        return lines;
    }

    public static List<Component> benchmark() {
        MercurizerBenchmarkResult result = MercurizerTuning.getLatestRaw();
        if (result == null) return List.of(Component.translatable("mercurizer.info.no_results"));
        List<Component> lines = new ArrayList<>();
        if (result.bufferUploadBandwidthMBps >= 0) {
            lines.add(Component.translatable("mercurizer.info.upload",
                    Math.round(result.bufferUploadBandwidthMBps), Math.round(result.smallBufferUploadBandwidthMBps)));
        }
        lines.add(Component.translatable("mercurizer.info.cpu", Math.round(result.cpuThroughputMOpsPerSec), result.availableProcessors));
        if (result.cpuSingleSectionsPerMs > 0) {
            lines.add(Component.translatable("mercurizer.info.building",
                    String.format("%.1f", result.cpuSingleSectionsPerMs), Math.round(result.cpuMultiSectionsPerMs)));
        }
        if (result.trianglesPerMs > 0) {
            String triangles = String.format("%.1f", result.trianglesPerMs / 1_000_000.0);
            lines.add(result.fillMPixelsPerMs > 0
                    ? Component.translatable("mercurizer.info.speed", Math.round(result.fillMPixelsPerMs), triangles)
                    : Component.translatable("mercurizer.info.triangles", triangles));
        }
        if (result.benchmarkConfidenceScore > 0) {
            lines.add(Component.translatable(result.isLowConfidence ? "mercurizer.info.confidence_low" : "mercurizer.info.confidence",
                    Math.round(result.benchmarkConfidenceScore * 100)));
        }
        return lines;
    }

    public static List<Component> tuning() {
        MercurizerConfig.Values config = MercurizerConfig.get();
        long textures = MercurizerTuning.getTextureAnimThresholdNs();
        Component animation = textures == Long.MAX_VALUE ? Component.translatable("mercurizer.info.animation.always")
                : config.textureAnimThresholdMs == null ? Component.translatable("mercurizer.info.animation.auto")
                : Component.translatable("mercurizer.info.animation.limit", textures / 1_000_000);
        return List.of(
                value("mercurizer.info.upload_share", "%.1f", MercurizerTuning.getBaseUploadFraction() * 100, config.uploadFractionPercent),
                value("mercurizer.info.min_budget", "%.3f", MercurizerTuning.getBaseMinUploadBudgetNs() / 1_000_000.0, config.minUploadBudgetMs),
                animation);
    }

    public static List<Component> status() {
        boolean scaling = MercurizerConfig.isEnabled(MercurizerConfig.get().dynamicUploadScaling);
        return List.of(
                Component.translatable("mercurizer.info.scaling", CommonComponents.optionStatus(scaling)),
                Component.translatable("mercurizer.info.meshing", CommonComponents.optionStatus(MercurizerMeshing.isEnabled())));
    }

    private static Component type(boolean integrated) {
        return Component.translatable(integrated ? "mercurizer.info.integrated" : "mercurizer.info.dedicated");
    }

    private static Component value(String key, String format, double value, Object configured) {
        MutableComponent line = Component.translatable(key, String.format(format, value));
        return configured == null ? line : line.append(" ").append(Component.translatable("mercurizer.info.configured"));
    }
}
