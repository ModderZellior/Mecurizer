package dev.edonme.mercurizer.client;

import dev.edonme.mercurizer.client.mesh.DistantLeaves;
import dev.edonme.mercurizer.client.mesh.MercurizerMeshing;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;
import java.util.function.Supplier;

public class MercurizerFeatureScreen extends Screen {
    private static final int ROW_HEIGHT = 22;

    private final Screen returnScreen;
    private int columnWidth;
    private int leftX;
    private int rightX;
    private int topY;
    private int toolsY;

    public MercurizerFeatureScreen(Screen returnScreen) {
        super(Component.translatable("mercurizer.options.title"));
        this.returnScreen = returnScreen;
    }

    @Override
    protected void init() {
        MercurizerConfig.Values config = MercurizerConfig.get();
        this.columnWidth = Math.min(200, (this.width - 30) / 2);
        this.leftX = this.width / 2 - this.columnWidth - 5;
        this.rightX = this.width / 2 + 5;
        this.topY = 72;
        this.toolsY = this.topY + ROW_HEIGHT * 3 + 13;

        addRenderableWidget(Button.builder(renderScaleLabel(config.renderScale), button -> {
                    config.renderScale = config.renderScale == null ? Boolean.TRUE : config.renderScale ? Boolean.FALSE : null;
                    MercurizerConfig.update(config);
                    button.setMessage(renderScaleLabel(config.renderScale));
                })
                .tooltip(Tooltip.create(Component.translatable("mercurizer.options.render_scale.tooltip")))
                .bounds(this.leftX, this.topY, this.columnWidth, 20)
                .build());
        addToggle(this.leftX, this.topY + ROW_HEIGHT, "distance_meshing", MercurizerMeshing.isEnabled(), value -> {
            config.distanceMeshing = value == MercurizerMeshing.isRecommended() ? null : value;
            rebuildChunks();
        }, CommonComponents.optionStatus(MercurizerMeshing.isRecommended()));
        addToggle(this.leftX, this.topY + ROW_HEIGHT * 2, "distant_leaves", DistantLeaves.enabled(), value -> {
            config.distantLeaves = value ? null : Boolean.FALSE;
            rebuildChunks();
        });

        addToggle(this.rightX, this.topY, "distant_mobs", MercurizerCrowdLimit.enabled(),
                value -> config.crowdLimit = value ? Boolean.TRUE : null);
        addToggle(this.rightX, this.topY + ROW_HEIGHT, "stutter_analysis", MercurizerConfig.isEnabled(config.stutterAnalysis),
                value -> config.stutterAnalysis = value ? null : Boolean.FALSE);
        if (MercurizerMemoryTip.applies()) {
            addRenderableWidget(Button.builder(Component.translatable("mercurizer.options.memory_tip"), button -> {
                        this.minecraft.keyboardHandler.setClipboard(MercurizerMemoryTip.arguments());
                        button.setMessage(Component.translatable("mercurizer.options.memory_tip.copied"));
                    })
                    .tooltip(Tooltip.create(MercurizerMemoryTip.explanation()))
                    .bounds(this.rightX, this.topY + ROW_HEIGHT * 2, this.columnWidth, 20)
                    .build());
        }

        addRenderableWidget(Button.builder(Component.translatable("mercurizer.options.save_report"), button -> {
                    String saved = MercurizerReportFile.save();
                    button.setMessage(Component.translatable(saved != null ? "mercurizer.options.save_report.done" : "mercurizer.options.save_report.failed"));
                    if (saved != null) button.setTooltip(Tooltip.create(Component.translatable("mercurizer.options.save_report.path", saved)));
                })
                .tooltip(Tooltip.create(Component.translatable("mercurizer.options.save_report.tooltip")))
                .bounds(this.leftX, this.toolsY, this.columnWidth, 20)
                .build());
        addRenderableWidget(Button.builder(Component.translatable("mercurizer.options.benchmark"), button -> {
                    this.minecraft.setScreenAndShow(new MercurizerBenchmarkScreen(this.returnScreen));
                })
                .tooltip(Tooltip.create(Component.translatable("mercurizer.options.benchmark.tooltip")))
                .bounds(this.rightX, this.toolsY, this.columnWidth, 20)
                .build());

        addTrial(this.leftX, "compare", MercurizerComparison::new);
        if (MercurizerCostScreen.hasSomethingToShow()) {
            addRenderableWidget(Button.builder(Component.translatable("mercurizer.options.costs"),
                            button -> this.minecraft.setScreenAndShow(new MercurizerCostScreen(this)))
                    .tooltip(Tooltip.create(Component.translatable("mercurizer.costs.show.tooltip")))
                    .bounds(this.rightX, this.toolsY + ROW_HEIGHT, this.columnWidth, 20)
                    .build());
        } else {
            addTrial(this.rightX, "costs", MercurizerCostFinder::new);
        }

        int third = (this.columnWidth * 2 - 10) / 3;
        int bottomY = this.height - 28;
        addRenderableWidget(Button.builder(Component.translatable("mercurizer.options.details"),
                        button -> this.minecraft.setScreenAndShow(new MercurizerInfoScreen(this)))
                .tooltip(Tooltip.create(Component.translatable("mercurizer.options.details.tooltip")))
                .bounds(this.leftX, bottomY, third, 20)
                .build());
        addRenderableWidget(Button.builder(Component.translatable("mercurizer.options.advanced"),
                        button -> this.minecraft.setScreenAndShow(new MercurizerConfigScreen(this)))
                .tooltip(Tooltip.create(Component.translatable("mercurizer.options.advanced.tooltip")))
                .bounds(this.width / 2 - third / 2, bottomY, third, 20)
                .build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
                .bounds(this.rightX + this.columnWidth - third, bottomY, third, 20)
                .build());
    }

    private void addTrial(int x, String key, Supplier<MercurizerTrial> trial) {
        boolean inWorld = this.minecraft.level != null;
        Button button = Button.builder(Component.translatable("mercurizer.options." + key), pressed -> {
                    MercurizerConfig.save();
                    this.minecraft.setScreenAndShow(null);
                    MercurizerTrial.start(trial.get());
                })
                .tooltip(Tooltip.create(Component.translatable(inWorld ? "mercurizer.options." + key + ".tooltip" : "mercurizer.trial.no_world")))
                .bounds(x, this.toolsY + ROW_HEIGHT, this.columnWidth, 20)
                .build();
        button.active = inWorld;
        addRenderableWidget(button);
    }

    private void addToggle(int x, int y, String key, boolean current, Consumer<Boolean> setter, Object... tooltipArgs) {
        addRenderableWidget(CycleButton.onOffBuilder(current)
                .withTooltip(v -> Tooltip.create(Component.translatable("mercurizer.options." + key + ".tooltip", tooltipArgs)))
                .create(x, y, this.columnWidth, 20, Component.translatable("mercurizer.options." + key),
                        (button, value) -> {
                            setter.accept(value);
                            MercurizerConfig.update(MercurizerConfig.get());
                        }));
    }

    private void rebuildChunks() {
        MercurizerConfig.update(MercurizerConfig.get());
        if (this.minecraft.level != null) {
            this.minecraft.levelRenderer.invalidateCompiledGeometry(this.minecraft.level, this.minecraft.options,
                    this.minecraft.gameRenderer.mainCamera(), this.minecraft.getBlockColors());
        }
    }

    private static Component renderScaleLabel(Boolean choice) {
        return CommonComponents.optionNameValue(Component.translatable("mercurizer.options.render_scale"),
                choice == null ? Component.translatable("mercurizer.options.auto") : CommonComponents.optionStatus(choice));
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, this.width, this.height, 0xD0101010);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        graphics.centeredText(this.font, this.title, this.width / 2, 10, 0xFFFFFF55);
        String advice = MercurizerBottleneck.advice();
        int y = 24;
        if (this.minecraft.level == null || !MercurizerBottleneck.isMeasured()) {
            graphics.centeredText(this.font, Component.translatable("mercurizer.options.not_measured"), this.width / 2, y, 0xFFFFFFFF);
        } else {
            graphics.centeredText(this.font, Component.translatable("mercurizer.limited_by", MercurizerBottleneck.describe()), this.width / 2, y, 0xFFFFFFFF);
            if (advice != null) {
                y += 11;
                graphics.centeredText(this.font, advice, this.width / 2, y, 0xFFDDDDDD);
            }
        }
        if (this.minecraft.level != null) {
            graphics.centeredText(this.font, MercurizerStutterAnalyzer.getSummary(), this.width / 2, y + 11, 0xFFAAAAAA);
        }
        graphics.text(this.font, Component.translatable("mercurizer.options.group.graphics"), this.leftX, this.topY - 11, 0xFFAAAAAA);
        graphics.text(this.font, Component.translatable("mercurizer.options.group.processor"), this.rightX, this.topY - 11, 0xFFAAAAAA);
        graphics.text(this.font, Component.translatable("mercurizer.options.group.tools"), this.leftX, this.toolsY - 11, 0xFFAAAAAA);
    }

    @Override
    public void onClose() {
        MercurizerConfig.save();
        this.minecraft.setScreenAndShow(this.returnScreen);
    }
}
