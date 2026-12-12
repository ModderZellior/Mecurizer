package net.caffeinemc.mods.sodium.client.platform.windows.api;

public class Imm32 {
    static {
    }

    public static boolean CheckIMEStatus() {
        long handle = User32.callGetKeyboardLayout(0);
        int langId = (int)(handle & 0xFFFF);

        return isImeLanguage(langId);
    }

    public static boolean isImeLanguage(int langId) {
        return langId == 2052 || langId == 1028 || langId == 3076 || langId == 4100 || langId == 1041 || langId == 1042;
    }
}
