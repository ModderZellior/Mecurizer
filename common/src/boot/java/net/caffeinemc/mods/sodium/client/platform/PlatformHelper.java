package net.caffeinemc.mods.sodium.client.platform;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PlatformHelper {
    private static final Logger LOGGER = LoggerFactory.getLogger("Sodium-EarlyDriverScanner");

    public static void showCriticalErrorAndClose(
            @Nullable NativeWindowHandle window,
            @NonNull String messageTitle,
            @NonNull String messageBody,
            @NonNull String helpUrl)
    {
        LOGGER.error(""" 
                ###ERROR_DESCRIPTION###
                
                For more information, please see: ###HELP_URL###"""
                .replace("###ERROR_DESCRIPTION###", messageBody)
                .replace("###HELP_URL###", helpUrl));

        MessageBox.showMessageBox(window, MessageBox.IconType.ERROR, messageTitle, messageBody, helpUrl);
        System.exit(1);
    }
}
