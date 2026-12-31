package dev.edonme.mercurizer.client;

public final class MercurizerCullPace {
    private static final long INTERVAL_NS = 25_000_000L;

    private MercurizerCullPace() {
    }

    public static boolean enabled() {
        return !Boolean.FALSE.equals(MercurizerConfig.get().cullPacing) && !MercurizerComparison.isSodiumOnly();
    }

    public static boolean tooSoon(long lastStart, long now) {
        return now - lastStart < INTERVAL_NS;
    }
}
