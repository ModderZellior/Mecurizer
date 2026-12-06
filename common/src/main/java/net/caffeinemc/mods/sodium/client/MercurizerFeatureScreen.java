package net.caffeinemc.mods.sodium.client;

import net.caffeinemc.mods.sodium.client.mesh.MercurizerMeshing;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

public class MercurizerFeatureScreen extends Screen {
    private static final int COLUMN_WIDTH = 200;
    private static final int ROW_HEIGHT = 22;

    private final Screen returnScreen;
    private int leftX;
    private int topY;

    public MercurizerFeatureScreen(Screen returnScreen) {
        super(Component.literal("Mercurizer Features"));
        this.returnScreen = returnScreen;
    }

    @Override
    protected void init() {
        MercurizerConfig.Values config = MercurizerConfig.get();
        this.leftX = this.width / 2 - COLUMN_WIDTH - 5;
        this.topY = 40;

        int y = this.topY;
        addRenderableWidget(CycleButton.onOffBuilder(MercurizerMeshing.isEnabled())
                .withTooltip(v -> Tooltip.create(Component.literal("Merges identical block faces into bigger ones, so far terrain needs fewer triangles. The closest chunks stay untouched, the middle range merges only faces that look exactly the same, the far range merges more and may shade slightly differently. Off while a shader pack is in use.")))
                .create(this.leftX, y, COLUMN_WIDTH, 20, Component.literal("Distance meshing"),
                        (button, value) -> {
                            config.distanceMeshing = value == MercurizerMeshing.isRecommended() ? null : value;
                            MercurizerConfig.update(config);
                            if (this.minecraft.level != null) {
                                this.minecraft.levelRenderer.invalidateCompiledGeometry(this.minecraft.level, this.minecraft.options,
                                        this.minecraft.gameRenderer.mainCamera(), this.minecraft.getBlockColors());
                            }
                        }));
        y += ROW_HEIGHT;
        addToggle(this.leftX, y, "Stutter analysis", config.stutterAnalysis,
                v -> config.stutterAnalysis = v,
                "Detects stutters and guesses the cause (garbage collection, memory, chunks, light, server). Shown in F3 and below.");

        if (MercurizerTesting.toolsVisible()) {
            int testY = this.height - 52;
            addRenderableWidget(CycleButton.onOffBuilder(MercurizerTestRecorder.isRecording())
                    .withTooltip(v -> Tooltip.create(Component.literal("Writes FPS, what limits your PC and what Mercurizer is doing to mercurizer/test-report.txt every 5 seconds.")))
                    .create(this.width / 2 - 205, testY, 200, 20, Component.literal("Record test data"),
                            (button, value) -> MercurizerTestRecorder.setRecording(value)));
            MercurizerTestHooks.addStopButton(this.width / 2 + 5, testY, this::rebuildWidgets, this::addRenderableWidget);
        }

        addRenderableWidget(Button.builder(Component.literal("Done"), button -> onClose())
                .bounds(this.width / 2 - 100, this.height - 28, 200, 20)
                .build());
    }

    private void addToggle(int x, int y, String label, Boolean current, Consumer<Boolean> setter, String tooltip) {
        addRenderableWidget(CycleButton.onOffBuilder(MercurizerConfig.isEnabled(current))
                .withTooltip(v -> Tooltip.create(Component.literal(tooltip)))
                .create(x, y, COLUMN_WIDTH, 20, Component.literal(label),
                        (button, value) -> {
                            setter.accept(value ? null : Boolean.FALSE);
                            MercurizerConfig.update(MercurizerConfig.get());
                        }));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        graphics.centeredText(this.font, this.title, this.width / 2, 12, 0xFFFFFF55);
        graphics.text(this.font, "Runtime", this.leftX, this.topY - 11, 0xFFAAAAAA);
        int settingsY = this.topY + ROW_HEIGHT * 2 + 3;
        graphics.text(this.font, MercurizerStutterAnalyzer.getSummary(), this.leftX, settingsY + 10, 0xFFDDDDDD);
    }

    @Override
    public void onClose() {
        MercurizerConfig.save();
        this.minecraft.setScreenAndShow(this.returnScreen);
    }
}
