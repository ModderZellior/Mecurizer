package dev.edonme.mercurizer.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;
import java.util.function.DoubleFunction;
import java.util.function.DoubleSupplier;

public class MercurizerConfigScreen extends Screen {
    private static final int ROW_HEIGHT = 22;

    private final Screen returnScreen;
    private int columnWidth;
    private int leftX;
    private int rightX;
    private int topY;

    public MercurizerConfigScreen(Screen returnScreen) {
        super(Component.translatable("mercurizer.advanced.title"));
        this.returnScreen = returnScreen;
    }

    @Override
    protected void init() {
        MercurizerConfig.Values config = MercurizerConfig.get();
        MercurizerBenchmarkResult benchmark = MercurizerTuning.getAppliedResult();
        int cores = Runtime.getRuntime().availableProcessors();

        this.columnWidth = Math.min(200, (this.width - 30) / 2);
        this.leftX = this.width / 2 - this.columnWidth - 5;
        this.rightX = this.width / 2 + 5;
        this.topY = 40;

        int y = this.topY;
        addRenderableWidget(new ValueSlider(leftX, y, columnWidth, "gpu_upload_large", 50, 20_000, 50,
                config.gpuLargeMBps,
                () -> benchmark != null ? benchmark.bufferUploadBandwidthMBps : 2_000,
                v -> String.format("%.0f MB/s", v),
                v -> config.gpuLargeMBps = v));
        y += ROW_HEIGHT;
        addRenderableWidget(new ValueSlider(leftX, y, columnWidth, "gpu_upload_small", 25, 10_000, 25,
                config.gpuSmallMBps,
                () -> benchmark != null ? benchmark.smallBufferUploadBandwidthMBps : 500,
                v -> String.format("%.0f MB/s", v),
                v -> config.gpuSmallMBps = v));
        y += ROW_HEIGHT;
        addRenderableWidget(new ValueSlider(leftX, y, columnWidth, "cpu", 50, 3_000, 10,
                config.cpuScore,
                () -> benchmark != null ? benchmark.cpuThroughputMOpsPerSec : 400,
                v -> String.format("%.0f", v),
                v -> config.cpuScore = v));
        y += ROW_HEIGHT;
        addRenderableWidget(new ValueSlider(leftX, y, columnWidth, "round_trip", 0.01, 2.0, 0.01,
                config.roundTripMs,
                () -> benchmark != null ? benchmark.smallBufferRoundTripNs / 1_000_000.0 : 0.2,
                v -> String.format("%.2f ms", v),
                v -> config.roundTripMs = v));

        y += ROW_HEIGHT + 14;
        addRenderableWidget(new ValueSlider(leftX, y, columnWidth, "upload_share", 0.5, 50, 0.1,
                config.uploadFractionPercent != null ? config.uploadFractionPercent.doubleValue() : null,
                () -> MercurizerTuning.getBenchmarkUploadFraction() * 100.0,
                v -> String.format("%.1f%%", v),
                v -> config.uploadFractionPercent = v != null ? v.floatValue() : null));
        y += ROW_HEIGHT;
        addRenderableWidget(new ValueSlider(leftX, y, columnWidth, "min_upload_budget", 0.05, 5.0, 0.01,
                config.minUploadBudgetMs != null ? config.minUploadBudgetMs.doubleValue() : null,
                () -> MercurizerTuning.getBenchmarkMinUploadBudgetNs() / 1_000_000.0,
                v -> String.format("%.2f ms", v),
                v -> config.minUploadBudgetMs = v != null ? v.floatValue() : null));
        y += ROW_HEIGHT;
        int textureOff = MercurizerConfig.TEXTURE_THRESHOLD_MAX_MS + 1;
        addRenderableWidget(new ValueSlider(leftX, y, columnWidth, "animations", MercurizerConfig.TEXTURE_THRESHOLD_MIN_MS, textureOff, 1,
                config.textureAnimThresholdMs != null ? config.textureAnimThresholdMs.doubleValue() : null,
                () -> {
                    long ns = MercurizerTuning.getBenchmarkTextureAnimThresholdNs();
                    return ns == Long.MAX_VALUE ? textureOff : ns / 1_000_000.0;
                },
                v -> v >= textureOff ? I18n.get("mercurizer.advanced.animations.always") : I18n.get("mercurizer.advanced.animations.above", Math.round(v)),
                v -> config.textureAnimThresholdMs = v != null ? v.intValue() : null));

        y = this.topY;
        addToggle(rightX, y, "dynamic_upload_scaling", true, config.dynamicUploadScaling,
                v -> config.dynamicUploadScaling = v);
        y += ROW_HEIGHT;
        addToggle(rightX, y, "stutter_recovery", true, config.antiStutter,
                v -> config.antiStutter = v);
        y += ROW_HEIGHT;
        addToggle(rightX, y, "vsync_uploads", true, config.vsyncConservative,
                v -> config.vsyncConservative = v);
        y += ROW_HEIGHT;
        addToggle(rightX, y, "cull_pacing", true, config.cullPacing,
                v -> config.cullPacing = v);

        y += ROW_HEIGHT + 14;
        addRenderableWidget(new ValueSlider(rightX, y, columnWidth, "chunk_threads", 1, cores, 1,
                config.chunkBuilderThreads != null ? config.chunkBuilderThreads.doubleValue() : null,
                () -> MercurizerRuntimePolicy.getDefaultChunkWorkerCount(),
                v -> String.format("%.0f", v),
                v -> config.chunkBuilderThreads = v != null ? v.intValue() : null));
        y += ROW_HEIGHT;
        addRenderableWidget(CycleButton.onOffBuilder(Boolean.TRUE.equals(config.safeStagingPath))
                .withTooltip(v -> Tooltip.create(Component.translatable("mercurizer.advanced.safe_staging.tooltip")))
                .create(rightX, y, this.columnWidth, 20, Component.translatable("mercurizer.advanced.safe_staging"),
                        (button, value) -> {
                            config.safeStagingPath = value ? true : null;
                            MercurizerConfig.update(config);
                        }));

        int bottomY = this.height - 28;
        addRenderableWidget(Button.builder(Component.translatable("mercurizer.advanced.reset"), button -> {
                    MercurizerConfig.update(new MercurizerConfig.Values());
                    rebuildWidgets();
                })
                .tooltip(Tooltip.create(Component.translatable("mercurizer.advanced.reset.tooltip")))
                .bounds(this.width / 2 - 155, bottomY, 150, 20)
                .build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
                .bounds(this.width / 2 + 5, bottomY, 150, 20)
                .build());
    }

    private void addToggle(int x, int y, String key, boolean fallback, Boolean current, Consumer<Boolean> setter) {
        addRenderableWidget(CycleButton.onOffBuilder(current != null ? current : fallback)
                .withTooltip(v -> Tooltip.create(Component.translatable("mercurizer.advanced." + key + ".tooltip")))
                .create(x, y, this.columnWidth, 20, Component.translatable("mercurizer.advanced." + key),
                        (button, value) -> {
                            setter.accept(value == fallback ? null : value);
                            MercurizerConfig.update(MercurizerConfig.get());
                        }));
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, this.width, this.height, 0xD0101010);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        graphics.centeredText(this.font, this.title, this.width / 2, 12, 0xFFFFFF55);
        graphics.text(this.font, Component.translatable("mercurizer.advanced.group.measurements"), this.leftX, this.topY - 11, 0xFFAAAAAA);
        graphics.text(this.font, Component.translatable("mercurizer.advanced.group.tuning"), this.leftX, this.topY + ROW_HEIGHT * 4 + 3, 0xFFAAAAAA);
        graphics.text(this.font, Component.translatable("mercurizer.advanced.group.behaviour"), this.rightX, this.topY - 11, 0xFFAAAAAA);
        graphics.text(this.font, Component.translatable("mercurizer.advanced.group.rejoin"), this.rightX, this.topY + ROW_HEIGHT * 4 + 3, 0xFFAAAAAA);
    }

    @Override
    public void onClose() {
        MercurizerConfig.save();
        this.minecraft.setScreen(this.returnScreen);
    }

    static class ValueSlider extends AbstractSliderButton {
        private final Component label;
        private final double min;
        private final double max;
        private final double step;
        private final DoubleSupplier benchmarkValue;
        private final DoubleFunction<String> format;
        private final Consumer<Double> setter;

        ValueSlider(int x, int y, int width, String key, double min, double max, double step, Double configured,
                    DoubleSupplier benchmarkValue, DoubleFunction<String> format, Consumer<Double> setter) {
            super(x, y, width, 20, Component.empty(), 0);
            this.label = Component.translatable("mercurizer.advanced." + key);
            this.min = min;
            this.max = max;
            this.step = step;
            this.benchmarkValue = benchmarkValue;
            this.format = format;
            this.setter = setter;
            double start = configured != null ? configured : benchmarkValue.getAsDouble();
            this.value = Math.max(0, Math.min(1, (start - min) / (max - min)));
            setTooltip(Tooltip.create(Component.translatable("mercurizer.advanced." + key + ".tooltip")));
            updateMessage();
        }

        private double current() {
            double raw = this.min + this.value * (this.max - this.min);
            return Math.max(this.min, Math.min(this.max, Math.round(raw / this.step) * this.step));
        }

        private boolean matchesBenchmark(double v) {
            return Math.abs(v - this.benchmarkValue.getAsDouble()) < this.step / 2;
        }

        @Override
        protected void updateMessage() {
            double v = current();
            String suffix = matchesBenchmark(v) ? "" : " *";
            setMessage(CommonComponents.optionNameValue(this.label, Component.literal(this.format.apply(v) + suffix)));
        }

        @Override
        protected void applyValue() {
            double v = current();
            this.setter.accept(matchesBenchmark(v) ? null : v);
            MercurizerConfig.update(MercurizerConfig.get());
        }
    }
}
