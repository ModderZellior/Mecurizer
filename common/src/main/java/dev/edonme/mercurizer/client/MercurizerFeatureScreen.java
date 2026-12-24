package dev.edonme.mercurizer.client;

import dev.edonme.mercurizer.client.mesh.DistantLeaves;
import dev.edonme.mercurizer.client.mesh.MercurizerMeshing;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

public class MercurizerFeatureScreen extends Screen {
    private static final int ROW_HEIGHT = 22;

    private final Screen returnScreen;
    private int columnWidth;
    private int leftX;
    private int rightX;
    private int topY;
    private int toolsY;

    public MercurizerFeatureScreen(Screen returnScreen) {
        super(Component.literal("Mercurizer"));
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
                .tooltip(Tooltip.create(Component.literal("Draws the world at 80, 72 or 66% resolution while the graphics card is too slow, and sharpens it back up. Goes back if that brings no extra FPS.\n\nAuto: dedicated cards only get help below 60 FPS.\nOn: always aims for your refresh rate or FPS limit.\n\nPaused with shader packs and Better Resolution.")))
                .bounds(this.leftX, this.topY, this.columnWidth, 20)
                .build());
        addToggle(this.leftX, this.topY + ROW_HEIGHT, "Distance meshing", MercurizerMeshing.isEnabled(), value -> {
            config.distanceMeshing = value == MercurizerMeshing.isRecommended() ? null : value;
            rebuildChunks();
        }, "Merges matching block faces of far terrain, so there are fewer triangles to draw. Close chunks stay untouched.\n\nRecommended for this PC: " + (MercurizerMeshing.isRecommended() ? "on" : "off") + ".\n\nPaused with shader packs.");
        addToggle(this.leftX, this.topY + ROW_HEIGHT * 2, "Simpler distant leaves", DistantLeaves.enabled(), value -> {
            config.distantLeaves = value ? null : Boolean.FALSE;
            rebuildChunks();
        }, "Leaves out the hidden sides between leaf blocks from 4 chunks away. Trees near you stay as they are.");

        addToggle(this.rightX, this.topY, "Fewer distant mobs", MercurizerCrowdLimit.enabled(),
                value -> config.crowdLimit = value ? Boolean.TRUE : null,
                "In big crowds, the furthest mobs are not drawn while the CPU keeps you below your FPS goal. They still move and act.\n\nPlayers, bosses and named, leashed, glowing or ridden mobs always stay visible.");
        addToggle(this.rightX, this.topY + ROW_HEIGHT, "Stutter analysis", MercurizerConfig.isEnabled(config.stutterAnalysis),
                value -> config.stutterAnalysis = value ? null : Boolean.FALSE,
                "Detects stutters and guesses the cause, such as memory, chunks or the server. Shown above and in F3.");
        if (MercurizerMobile.isMobile()) {
            addToggle(this.rightX, this.topY + ROW_HEIGHT * 2, "Heat guard", MercurizerHeatGuard.enabled(),
                    value -> config.heatGuard = value ? Boolean.TRUE : null,
                    "Holds the game at 45 FPS when the phone gets hot, and at 30 FPS when it gets very hot, until it cools down.");
        }

        addRenderableWidget(Button.builder(Component.literal("Save report"), button -> {
                    String saved = MercurizerReportFile.save();
                    button.setMessage(Component.literal(saved != null ? "Report saved" : "Saving failed, see the log"));
                    if (saved != null) button.setTooltip(Tooltip.create(Component.literal("Saved to " + saved)));
                })
                .tooltip(Tooltip.create(Component.literal("Writes your hardware, settings and mods to a text file in the mercurizer folder. Attach it when you report a problem.")))
                .bounds(this.leftX, this.toolsY, this.columnWidth, 20)
                .build());
        addRenderableWidget(Button.builder(Component.literal("Run benchmark again"), button -> {
                    this.minecraft.setScreenAndShow(new MercurizerBenchmarkScreen(this.returnScreen));
                })
                .tooltip(Tooltip.create(Component.literal("Measures your hardware again. Useful after a new graphics card or driver.")))
                .bounds(this.rightX, this.toolsY, this.columnWidth, 20)
                .build());

        if (MercurizerTesting.toolsVisible()) {
            MercurizerTestHooks.addMenuButtons(this.returnScreen, this.width / 2, this.height - 70, this::addRenderableWidget);
            addRenderableWidget(CycleButton.onOffBuilder(MercurizerTestRecorder.isRecording())
                    .withTooltip(v -> Tooltip.create(Component.literal("Writes FPS, what limits your PC and what Mercurizer is doing to mercurizer/test-report.txt every 5 seconds.")))
                    .create(this.leftX, this.height - 49, this.columnWidth, 20, Component.literal("Record test data"),
                            (button, value) -> MercurizerTestRecorder.setRecording(value)));
            MercurizerTestHooks.addStopButton(this.rightX, this.height - 49, this::rebuildWidgets, this::addRenderableWidget);
        }

        int third = (this.columnWidth * 2 - 10) / 3;
        int bottomY = this.height - 28;
        addRenderableWidget(Button.builder(Component.literal("Details..."),
                        button -> this.minecraft.setScreenAndShow(new MercurizerInfoScreen(this)))
                .tooltip(Tooltip.create(Component.literal("Your hardware, the benchmark results and the values in use.")))
                .bounds(this.leftX, bottomY, third, 20)
                .build());
        addRenderableWidget(Button.builder(Component.literal("Advanced..."),
                        button -> this.minecraft.setScreenAndShow(new MercurizerConfigScreen(this)))
                .tooltip(Tooltip.create(Component.literal("Fine tuning for chunk uploads, threads and animations. The benchmark sets these for you.")))
                .bounds(this.width / 2 - third / 2, bottomY, third, 20)
                .build());
        addRenderableWidget(Button.builder(Component.literal("Done"), button -> onClose())
                .bounds(this.rightX + this.columnWidth - third, bottomY, third, 20)
                .build());
    }

    private void addToggle(int x, int y, String label, boolean current, Consumer<Boolean> setter, String tooltip) {
        addRenderableWidget(CycleButton.onOffBuilder(current)
                .withTooltip(v -> Tooltip.create(Component.literal(tooltip)))
                .create(x, y, this.columnWidth, 20, Component.literal(label),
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
        return Component.literal("Render scale: " + (choice == null ? "Auto" : choice ? "On" : "Off"));
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, this.width, this.height, 0xD0101010);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        graphics.centeredText(this.font, this.title, this.width / 2, 10, 0xFFFFFF55);
        String limit = MercurizerBottleneck.describe();
        String advice = MercurizerBottleneck.advice();
        int y = 24;
        if (this.minecraft.level == null || limit.startsWith("not measured")) {
            graphics.centeredText(this.font, "Play for a moment to see what limits your FPS.", this.width / 2, y, 0xFFFFFFFF);
        } else {
            graphics.centeredText(this.font, "Limited by: " + limit, this.width / 2, y, 0xFFFFFFFF);
            if (advice != null) {
                y += 11;
                graphics.centeredText(this.font, advice, this.width / 2, y, 0xFFDDDDDD);
            }
        }
        if (this.minecraft.level != null) {
            graphics.centeredText(this.font, MercurizerStutterAnalyzer.getSummary().split("\\. Tip:")[0], this.width / 2, y + 11, 0xFFAAAAAA);
        }
        graphics.text(this.font, "Graphics", this.leftX, this.topY - 11, 0xFFAAAAAA);
        graphics.text(this.font, "Processor", this.rightX, this.topY - 11, 0xFFAAAAAA);
        graphics.text(this.font, "Tools", this.leftX, this.toolsY - 11, 0xFFAAAAAA);
    }

    @Override
    public void onClose() {
        MercurizerConfig.save();
        this.minecraft.setScreenAndShow(this.returnScreen);
    }
}
