package net.caffeinemc.mods.sodium.desktop.utils.browse;

import java.io.IOException;

public interface BrowseUrlHandler {
    void browseTo(String url) throws IOException;

    static BrowseUrlHandler createImplementation() {
        if (XDGImpl.isSupported()) {
            return new XDGImpl();
        } else if (CrossPlatformImpl.isSupported()) {
            return new CrossPlatformImpl();
        }

        return null;
    }
}
