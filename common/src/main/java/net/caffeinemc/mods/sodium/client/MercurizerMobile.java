package net.caffeinemc.mods.sodium.client;

import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

public final class MercurizerMobile {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mercurizer");
    private static final int SAFE_WORLD_FRAMES = 300;
    private static final boolean ANDROID = detectAndroid();
    private static final boolean ARM = detectArm();

    private MercurizerMobile() {}

    private static boolean detectAndroid() {
        try {
            if (System.getenv("ANDROID_ROOT") != null || System.getenv("ANDROID_DATA") != null) return true;
            if (System.getenv("POJAV_RENDERER") != null) return true;
            if (System.getProperty("java.vendor", "").toLowerCase(Locale.ROOT).contains("android")) return true;
            return new File("/system/build.prop").exists();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean detectArm() {
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        return arch.contains("aarch64") || arch.contains("arm");
    }

    public static boolean isMobileGpu(String renderer, String vendor, String version) {
        String r = renderer.toLowerCase(Locale.ROOT);
        String v = vendor.toLowerCase(Locale.ROOT);
        String ver = version.toLowerCase(Locale.ROOT);
        if (r.contains("adreno") || r.contains("mali") || r.contains("powervr") || r.contains("xclipse")
                || r.contains("immortalis") || r.contains("videocore") || r.contains("maleoon")) return true;
        if (v.contains("qualcomm") || v.contains("imagination") || (v.equals("arm") || v.startsWith("arm "))) return true;
        return r.contains("gl4es") || r.contains("krypton") || r.contains("mobileglues") || r.contains("ltw")
                || ver.contains("opengl es") || ver.contains("gl4es") || ver.contains("krypton");
    }

    public static boolean isAndroid() {
        return ANDROID;
    }

    private static volatile Boolean mobileGpu;

    static void forgetGpu() {
        mobileGpu = null;
    }

    public static boolean isMobile() {
        if (ANDROID) return true;
        Boolean known = mobileGpu;
        if (known != null) return known;
        MercurizerCapabilities caps = MercurizerCapabilities.getCached();
        if (caps == null) return false;
        boolean mobile = isMobileGpu(caps.renderer, caps.vendor, caps.version);
        mobileGpu = mobile;
        return mobile;
    }

    public static int chunkWorkerLimit(int cores) {
        return Math.max(1, Math.min(2, cores / 4));
    }

    private static Boolean shaderPatchAllowed;
    private static File startMarker;
    private static int worldFrames;

    public static boolean allowShaderPatch() {
        if (shaderPatchAllowed != null) return shaderPatchAllowed;
        if (!ANDROID) {
            shaderPatchAllowed = true;
            return true;
        }
        File dir = new File(Minecraft.getInstance().gameDirectory, "mercurizer");
        File off = new File(dir, "phone-shader-patch-off");
        startMarker = new File(dir, "phone-shader-check");
        if (off.exists()) {
            shaderPatchAllowed = false;
        } else if (startMarker.exists()) {
            LOGGER.warn("[Mercurizer] The last start ended while building the terrain shaders, meshing shaders stay off on this phone");
            try {
                dir.mkdirs();
                off.createNewFile();
            } catch (IOException ignored) {
            }
            startMarker.delete();
            shaderPatchAllowed = false;
        } else {
            try {
                dir.mkdirs();
                startMarker.createNewFile();
            } catch (IOException ignored) {
            }
            shaderPatchAllowed = true;
        }
        return shaderPatchAllowed;
    }

    public static boolean isShaderPatchAllowed() {
        return shaderPatchAllowed == null || shaderPatchAllowed;
    }

    public static void onFrame(Minecraft mc) {
        if (startMarker == null || mc.level == null) return;
        if (++worldFrames >= SAFE_WORLD_FRAMES) {
            startMarker.delete();
            startMarker = null;
        }
    }

    public static int testRenderDistance() {
        return isMobile() ? 8 : 16;
    }

    public static String describe() {
        if (!isMobile()) return null;
        return (ANDROID ? "Android" : "mobile GPU") + (ARM ? ", ARM CPU" : "");
    }
}
