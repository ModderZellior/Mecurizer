package dev.edonme.mercurizer.client.mesh;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class MercurizerShaderGuard {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mercurizer");

    private static volatile boolean tripped = false;
    private static volatile boolean pending = false;
    private static volatile String reason = null;

    private MercurizerShaderGuard() {
    }

    public static boolean tripped() {
        return tripped;
    }

    public static String reason() {
        return reason;
    }

    public static void failed(String pipeline) {
        MergeShaderPatch.disable();
        if (tripped) return;
        tripped = true;
        pending = true;
        reason = pipeline;
        LOGGER.warn("[Mercurizer] {} didn't compile with our shader patch, building it again without it. Face merging stays off.", pipeline);
    }

    public static void beforeFrame() {
        if (!pending) return;
        pending = false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) mc.levelRenderer.invalidateCompiledGeometry(mc.level, mc.options, mc.gameRenderer.mainCamera(), mc.getBlockColors());
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal("[Mercurizer] Face merging turned off: another mod changes Sodium's terrain shader."));
        }
    }
}
