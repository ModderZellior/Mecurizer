package net.caffeinemc.mods.sodium.client.platform.windows.api;

import org.lwjgl.system.JNI;
import org.lwjgl.system.SharedLibrary;

import static org.lwjgl.system.APIUtil.apiCreateLibrary;
import static org.lwjgl.system.APIUtil.apiGetFunctionAddressOptional;
import static org.lwjgl.system.MemoryUtil.NULL;

public class Gdi32 {
    private static final SharedLibrary LIBRARY = apiCreateLibrary("gdi32");

    public static final long PFN_D3DKMTQueryAdapterInfo = apiGetFunctionAddressOptional(LIBRARY, "D3DKMTQueryAdapterInfo");
    public static final long PFN_D3DKMTCloseAdapter = apiGetFunctionAddressOptional(LIBRARY, "D3DKMTCloseAdapter");
    public static final long PFN_D3DKMTEnumAdapters = apiGetFunctionAddressOptional(LIBRARY, "D3DKMTEnumAdapters");

    public static boolean isD3DKMTSupported() {
        return PFN_D3DKMTQueryAdapterInfo != NULL && PFN_D3DKMTCloseAdapter != NULL && PFN_D3DKMTEnumAdapters != NULL;
    }

    public static int nd3dKmtQueryAdapterInfo(long ptr) {
        return JNI.callPI(ptr, checkPfn(PFN_D3DKMTQueryAdapterInfo));
    }

    public static int nD3DKMTEnumAdapters(long ptr) {
        return JNI.callPI(ptr, checkPfn(PFN_D3DKMTEnumAdapters));
    }

    public static int nD3DKMTCloseAdapter(long ptr) {
        return JNI.callPI(ptr, checkPfn(PFN_D3DKMTCloseAdapter));
    }

    private static long checkPfn(long pfn) {
        if (pfn == NULL) {
            throw new NullPointerException("Function pointer not available");
        }

        return pfn;
    }
}
