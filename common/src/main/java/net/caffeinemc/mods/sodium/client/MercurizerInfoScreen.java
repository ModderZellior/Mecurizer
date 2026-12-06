package net.caffeinemc.mods.sodium.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class MercurizerInfoScreen extends Screen {
    private final Screen returnScreen;

    public MercurizerInfoScreen(Screen returnScreen) {
        super(Component.literal("Mercurizer"));
        this.returnScreen = returnScreen;
    }

    @Override
    protected void init() {
        int centerX = this.width / 2;
        int bottomY = this.height - 30;

        addRenderableWidget(Button.builder(
                Component.literal("Re-run Benchmark"),
                btn -> Minecraft.getInstance().setScreenAndShow(new MercurizerBenchmarkScreen(this.returnScreen)))
                .bounds(centerX - 155, bottomY, 100, 20)
                .build());

        addRenderableWidget(Button.builder(
                Component.literal("Config"),
                btn -> Minecraft.getInstance().setScreenAndShow(new MercurizerConfigScreen(this)))
                .bounds(centerX - 50, bottomY, 100, 20)
                .build());

        addRenderableWidget(Button.builder(
                Component.literal("Close"), btn -> onClose())
                .bounds(centerX + 55, bottomY, 100, 20)
                .build());

        if (MercurizerTesting.toolsVisible()) {
            MercurizerTestHooks.addMenuButtons(this.returnScreen, centerX, bottomY - 24, this::addRenderableWidget);
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, this.width, this.height, 0xD0101010);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);

        graphics.centeredText(this.font, "Mercurizer", this.width / 2, 12, 0xFFFFFF55);

        int x = 20;
        int y = 30;
        int bottom = this.height - 60;
        List<String> lines = buildLines();
        int needed = 0;
        for (String line : lines) needed += line.isEmpty() ? 4 : 10;
        // too tall for one column on small windows, so the second half moves to the right instead of under the buttons
        int split = needed > bottom - y ? lines.indexOf("§Active Tuning") : -1;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (i == split) {
                x = this.width / 2 + 10;
                y = 30;
            }
            if (line.isEmpty()) {
                y += 4;
            } else if (line.startsWith("§")) {
                graphics.text(this.font, line.substring(1), x, y, 0xFFAAAAAA);
                y += 10;
            } else {
                graphics.text(this.font, line, x, y, 0xFFFFFFFF);
                y += 10;
            }
        }
    }

    private List<String> buildLines() {
        List<String> lines = new ArrayList<>();
        MercurizerCapabilities caps = MercurizerCapabilities.getCached();

        lines.add("§Hardware");
        String mobile = MercurizerMobile.describe();
        if (mobile != null) lines.add("Device: " + mobile + " (phone settings active)");
        if (caps != null) {
            lines.add("GPU: " + caps.renderer);
            lines.add("Vendor: " + caps.vendor);
            lines.add("Driver: " + caps.version);
            if (caps.totalVramMb > 0) lines.add("VRAM: " + caps.totalVramMb + " MB");
            lines.add("Type: " + (caps.isIntegratedGpu() ? "Integrated GPU" : "Dedicated GPU"));
        } else {
            MercurizerVulkanDeviceInfo vkInfo = MercurizerVulkanProbe.probe();
            if (vkInfo != null) {
                lines.add("GPU: " + vkInfo.deviceName);
                lines.add("Backend: Vulkan");
                if (vkInfo.vramMb > 0) lines.add("VRAM: " + vkInfo.vramMb + " MB");
                lines.add("Type: " + (vkInfo.isIntegrated ? "Integrated GPU" : "Dedicated GPU"));
            } else {
                lines.add("Backend: Vulkan");
                lines.add("GPU info unavailable");
            }
        }

        lines.add("");
        lines.add("§Benchmark");
        MercurizerBenchmarkResult result = MercurizerTuning.getLatestRaw();
        if (result != null) {
            if (result.bufferUploadBandwidthMBps >= 0) {
                lines.add(String.format("GPU upload: %.0f MB/s (large), %.0f MB/s (small)",
                        result.bufferUploadBandwidthMBps, result.smallBufferUploadBandwidthMBps));
            }
            lines.add(String.format("CPU score: %.0f x %d threads",
                    result.cpuThroughputMOpsPerSec, result.availableProcessors));
            if (result.cpuSingleSectionsPerMs > 0) {
                lines.add(String.format("Chunk building: %.1f sections/ms (1 thread), %.0f (all threads)",
                        result.cpuSingleSectionsPerMs, result.cpuMultiSectionsPerMs));
            }
            if (result.trianglesPerMs > 0) {
                lines.add(result.fillMPixelsPerMs > 0
                        ? String.format("GPU: %.0f Mpx/ms fill, %.1f M triangles/ms", result.fillMPixelsPerMs, result.trianglesPerMs / 1_000_000.0)
                        : String.format("GPU: %.1f M triangles/ms", result.trianglesPerMs / 1_000_000.0));
            }
            lines.add("Limited by: " + MercurizerBottleneck.describe());
            String advice = MercurizerBottleneck.advice();
            if (advice != null) lines.add(advice);
            if (result.benchmarkConfidenceScore > 0) {
                String confLine = String.format("Confidence: CoV %.0f%%", result.benchmarkConfidenceScore * 100);
                if (result.isLowConfidence) confLine += " [LOW]";
                lines.add(confLine);
            }
            lines.add("Source: " + (result.isRefined ? "Refined (adaptive)" : "Synthetic"));
        } else {
            lines.add("No benchmark results yet");
        }

        lines.add("");
        lines.add("§Active Tuning");
        MercurizerConfig.Values config = MercurizerConfig.get();
        lines.add(String.format("Upload fraction: %.1f%%", MercurizerTuning.getBaseUploadFraction() * 100)
                + configured(config.uploadFractionPercent));
        lines.add(String.format("Min upload budget: %.3f ms", MercurizerTuning.getBaseMinUploadBudgetNs() / 1_000_000.0)
                + configured(config.minUploadBudgetMs));
        long texThresh = MercurizerTuning.getTextureAnimThresholdNs();
        lines.add("Texture animation: " + (texThresh == Long.MAX_VALUE
                ? "Always on" : String.format("%.0f ms threshold", texThresh / 1_000_000.0))
                + configured(config.textureAnimThresholdMs));

        lines.add("");
        lines.add("§Optimisation Status");
        boolean safePath = MercurizerRuntimePolicy.preferSafeStagingPath();
        lines.add("Safe staging path: " + (safePath ? "Active" : "Inactive"));
        lines.add("RGSS: " + (safePath ? "Disabled (safe staging active)" : "Active"));
        lines.add("Dynamic upload scaling: " + (MercurizerConfig.isEnabled(config.dynamicUploadScaling) ? "Active" : "Off (config)"));
        lines.add("Texture animation throttle: " + (texThresh == Long.MAX_VALUE ? "Off" : "Active"));
        MercurizerBenchmarkResult applied = MercurizerTuning.getLastResult();
        if (!MercurizerConfig.isEnabled(config.adaptiveRefinement)) {
            lines.add("Adaptive refinement: Off (config)");
        } else if (applied != null) {
            lines.add("Adaptive refinement: " + (applied.isRefined ? "Complete" : "Pending (play 2 min in stable scene)"));
        }

        return lines;
    }

    private static String configured(Object override) {
        return override != null ? " (config)" : "";
    }

    @Override
    public void onClose() {
        this.minecraft.setScreenAndShow(this.returnScreen);
    }
}
