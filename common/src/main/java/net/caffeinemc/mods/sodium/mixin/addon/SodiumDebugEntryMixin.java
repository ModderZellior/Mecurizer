package net.caffeinemc.mods.sodium.mixin.addon;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.caffeinemc.mods.sodium.client.MercurizerBenchmarkResult;
import net.caffeinemc.mods.sodium.client.MercurizerCapabilities;
import net.caffeinemc.mods.sodium.client.MercurizerMobile;
import net.caffeinemc.mods.sodium.client.MercurizerBottleneck;
import net.caffeinemc.mods.sodium.client.MercurizerStutterAnalyzer;
import net.caffeinemc.mods.sodium.client.mesh.MercurizerMeshing;
import net.caffeinemc.mods.sodium.client.mesh.MergeStats;
import net.caffeinemc.mods.sodium.client.MercurizerTuning;
import net.caffeinemc.mods.sodium.client.MercurizerVulkanDeviceInfo;
import net.caffeinemc.mods.sodium.client.MercurizerVulkanProbe;
import net.caffeinemc.mods.sodium.client.gui.SodiumDebugEntry;
import net.minecraft.client.gui.components.debug.DebugFact;
import net.minecraft.client.gui.components.debug.DebugGroup;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.function.Consumer;

@Mixin(SodiumDebugEntry.class)
public class SodiumDebugEntryMixin {

    @ModifyArg(
            method = "<clinit>",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/components/debug/DebugGroup$Builder;titled(Ljava/lang/String;)Lnet/minecraft/client/gui/components/debug/DebugGroup$Builder;"))
    private static String renameGroup(String title) {
        return "Sodium".equals(title) ? "Mercurizer" : title;
    }

    @WrapOperation(
            method = "display",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/components/debug/DebugScreenDisplayer;addFactToGroup(Lnet/minecraft/client/gui/components/debug/DebugGroup;Ljava/lang/String;Ljava/util/function/Consumer;)V"))
    private void addMercurizerDebugInfo(DebugScreenDisplayer displayer, DebugGroup group, String key, Consumer<DebugFact> fact, Operation<Void> original) {
        original.call(displayer, group, key, fact);

        MercurizerCapabilities caps = MercurizerCapabilities.getCached();
        MercurizerBenchmarkResult result = MercurizerTuning.getLastResult();

        if (caps != null) {
            displayer.addToGroup(group, "GPU: " + caps.renderer);
            String mobile = MercurizerMobile.describe();
            if (mobile != null) displayer.addToGroup(group, "Device: " + mobile + " (phone settings)");
            if (caps.totalVramMb > 0) {
                displayer.addToGroup(group, "VRAM: " + caps.totalVramMb + " MB");
            }
            if (caps.isIntegratedGpu()) {
                displayer.addToGroup(group, "WARNING: Running on integrated GPU - see Mercurizer settings");
            }
        } else {
            MercurizerVulkanDeviceInfo vkInfo = MercurizerVulkanProbe.probe();
            if (vkInfo != null) {
                displayer.addToGroup(group, "GPU: " + vkInfo.deviceName + " (Vulkan)");
                if (vkInfo.vramMb > 0) {
                    displayer.addToGroup(group, "VRAM: " + vkInfo.vramMb + " MB");
                }
                if (vkInfo.isIntegrated) {
                    displayer.addToGroup(group, "WARNING: Running on integrated GPU - see Mercurizer settings");
                }
            }
        }
        if (result != null) {
            displayer.addToGroup(group, String.format("GPU upload: %.0f MB/s (large) / %.0f MB/s (small)",
                    result.bufferUploadBandwidthMBps, result.smallBufferUploadBandwidthMBps));
            displayer.addToGroup(group, String.format("CPU score: %.0f x %d threads",
                    result.cpuThroughputMOpsPerSec, result.availableProcessors));
            displayer.addToGroup(group, "Benchmark: " + (result.isRefined ? "Refined" : "Synthetic"));
        }
        float liveFraction = MercurizerTuning.getUploadFraction();
        float baseFraction = MercurizerTuning.getBaseUploadFraction();
        long  liveBudget   = MercurizerTuning.getMinUploadBudgetNs();
        long  baseBudget   = MercurizerTuning.getBaseMinUploadBudgetNs();
        boolean dynamicActive = Math.abs(liveFraction - baseFraction) > 0.005f
                             || Math.abs(liveBudget - baseBudget) > 100_000L;
        if (dynamicActive) {
            displayer.addToGroup(group, String.format("Upload: base %.1f%% -> live %.1f%% (adapting) / budget %.2f ms",
                    baseFraction * 100, liveFraction * 100, liveBudget / 1_000_000.0));
        } else {
            displayer.addToGroup(group, String.format("Upload: %.1f%% frame / budget %.2f ms",
                    baseFraction * 100, liveBudget / 1_000_000.0));
        }
        double idle = MercurizerBottleneck.getGpuIdle();
        displayer.addToGroup(group, String.format("Limited by: %s (GPU idle %s, swap wait %.0f%%)",
                MercurizerBottleneck.describe(), idle < 0 ? "n/a" : String.format("%.0f%%", idle * 100),
                MercurizerBottleneck.getSwapShare() * 100));
        if (MercurizerMeshing.isEnabled()) {
            long[] t = MergeStats.totals();
            displayer.addToGroup(group, String.format("Meshing: vanilla <%d, exact <%d, fast beyond / %d faces -> %d quads",
                    MercurizerMeshing.getVanillaRadius(), MercurizerMeshing.getExactRadius(), t[0], t[1]));
        }
        if (MercurizerStutterAnalyzer.isEnabled() && MercurizerStutterAnalyzer.getLastCause() != null) {
            displayer.addToGroup(group, String.format("Stutters: %d / last: %s, %.0f ms, %ds ago",
                    MercurizerStutterAnalyzer.getTotal(),
                    MercurizerStutterAnalyzer.getLastCause().label,
                    MercurizerStutterAnalyzer.getLastStutterFrameNs() / 1_000_000.0,
                    MercurizerStutterAnalyzer.getLastStutterAgeMs() / 1000));
        }
        if (caps != null) {
            String exts = (caps.hasDirectStateAccess ? "DSA " : "") +
                          (caps.hasBufferStorage ? "BufStore " : "") +
                          (caps.hasMultiDrawIndirect ? "MDI " : "") +
                          (caps.hasTimerQuery ? "Timer " : "") +
                          (caps.hasAnisotropicFiltering ? String.format("Aniso%.0fx ", caps.maxAnisotropy) : "");
            if (!exts.isBlank()) {
                displayer.addToGroup(group, "Ext: " + exts.strip());
            }
        }
    }
}
