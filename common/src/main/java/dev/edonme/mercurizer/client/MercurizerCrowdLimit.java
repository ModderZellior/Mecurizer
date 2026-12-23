package dev.edonme.mercurizer.client;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;

public final class MercurizerCrowdLimit {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mercurizer");

    private static final int[] STEPS = {0, 48, 32, 24};
    private static final int WINDOW_FRAMES = 120;
    private static final int CROWD = 30;
    private static final int STREAK = 3;
    private static final int HOLD = 60;

    private static int step;
    private static int forced = -1;
    private static int drawn, hidden;
    private static int hiddenPerFrame;
    private static int downStreak, upStreak, checkWindows, holdWindows, tries;
    private static double fpsBefore;
    private static int stepBefore;

    private MercurizerCrowdLimit() {
    }

    public static boolean enabled() {
        Boolean configured = MercurizerConfig.get().crowdLimit;
        return configured != null && configured;
    }

    static void force(int blocks) {
        forced = blocks;
    }

    public static boolean keep(Entity entity, double cameraX, double cameraY, double cameraZ) {
        if (!(entity instanceof Mob mob)) return true;
        int limit = forced >= 0 ? forced : STEPS[step];
        if (limit > 0 && entity.distanceToSqr(cameraX, cameraY, cameraZ) > (double) limit * limit && !important(mob)) {
            hidden++;
            return false;
        }
        drawn++;
        return true;
    }

    private static boolean important(Mob mob) {
        return mob.getBbWidth() > 2 || mob.getBbHeight() > 3 || mob.hasCustomName() || mob.isLeashed()
                || mob.isVehicle() || mob.isPassenger() || mob.isCurrentlyGlowing();
    }

    static void onWindow(MercurizerBottleneck.Kind kind, double fps) {
        int drawnNow = drawn / WINDOW_FRAMES;
        hiddenPerFrame = hidden / WINDOW_FRAMES;
        drawn = hidden = 0;
        if (!enabled() || MercurizerRuntimePolicy.isTestRunning()) {
            step = 0;
            downStreak = upStreak = checkWindows = holdWindows = tries = 0;
            return;
        }
        if (checkWindows > 0) {
            if (--checkWindows == 0 && fps < fpsBefore * 1.03) {
                setStep(stepBefore, String.format(Locale.ROOT, "no gain, %.0f FPS before and %.0f after", fpsBefore, fps));
                holdWindows = HOLD << Math.min(tries++, 3);
            }
            return;
        }
        if (holdWindows > 0) holdWindows--;
        double goal = MercurizerRenderScale.goalFps();
        boolean down = kind == MercurizerBottleneck.Kind.CPU && fps < goal * 0.95 && drawnNow >= CROWD
                && step < STEPS.length - 1 && holdWindows == 0;
        boolean up = step > 0 && (hiddenPerFrame == 0 || fps > goal * 1.2 || fps >= goal * 0.95 && holdWindows == 0);
        downStreak = down ? downStreak + 1 : 0;
        upStreak = up ? upStreak + 1 : 0;
        if (downStreak >= STREAK) {
            fpsBefore = fps;
            stepBefore = step;
            setStep(step + 1, String.format(Locale.ROOT, "processor limit at %.0f FPS with %d mobs, goal %.0f", fps, drawnNow, goal));
            checkWindows = STREAK;
            holdWindows = HOLD << Math.min(tries++, 3);
        } else if (upStreak >= STREAK) {
            if (hiddenPerFrame == 0) tries = 0;
            setStep(step - 1, String.format(Locale.ROOT, "room at %.0f FPS", fps));
            holdWindows = 0;
        }
    }

    private static void setStep(int next, String why) {
        step = next;
        downStreak = upStreak = 0;
        LOGGER.info("[Mercurizer] Mobs drawn {} ({})", STEPS[step] == 0 ? "at any distance" : "up to " + STEPS[step] + " blocks", why);
    }

    static String describe() {
        if (forced < 0 && !enabled()) return "off";
        int limit = forced >= 0 ? forced : STEPS[step];
        return limit == 0 ? "on, no limit needed" : "up to " + limit + " blocks, " + hiddenPerFrame + " mobs left out";
    }
}
