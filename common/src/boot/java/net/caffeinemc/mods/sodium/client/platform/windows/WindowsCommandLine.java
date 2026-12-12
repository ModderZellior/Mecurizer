package net.caffeinemc.mods.sodium.client.platform.windows;

import net.caffeinemc.mods.sodium.client.platform.windows.api.Kernel32;
import org.lwjgl.system.MemoryUtil;
import java.nio.BufferOverflowException;
import java.nio.ByteBuffer;
import java.util.Objects;

public class WindowsCommandLine {
    private static CommandLineHook ACTIVE_COMMAND_LINE_HOOK;

    public static void setCommandLine(String modifiedCmdline) {
        if (ACTIVE_COMMAND_LINE_HOOK != null) {
            throw new IllegalStateException("Command line is already modified");
        }

        var pCmdline = Kernel32.getCommandLine();
        var pCmdlineA = Kernel32.getCommandLineA();

        var cmdline = MemoryUtil.memUTF16(pCmdline);
        var cmdlineLen = MemoryUtil.memLengthUTF16(cmdline, true);

        var cmdlineA = MemoryUtil.memASCII(pCmdlineA);
        var cmdLineLenA = MemoryUtil.memLengthASCII(cmdlineA, true);

        if (MemoryUtil.memLengthUTF16(modifiedCmdline, true) > cmdlineLen) {
            throw new BufferOverflowException();
        }

        if (MemoryUtil.memLengthASCII(modifiedCmdline, true) > cmdLineLenA) {
            throw new BufferOverflowException();
        }

        ByteBuffer buffer = MemoryUtil.memByteBuffer(pCmdline, cmdlineLen);
        ByteBuffer bufferA = MemoryUtil.memByteBuffer(pCmdlineA, cmdLineLenA);

        MemoryUtil.memUTF16(modifiedCmdline, true, buffer);
        MemoryUtil.memASCII(modifiedCmdline, true, bufferA);

        if (!Objects.equals(modifiedCmdline, MemoryUtil.memUTF16(pCmdline))) {
            throw new RuntimeException("Sanity check failed, the command line arguments did not appear to change");
        }
        if (!Objects.equals(modifiedCmdline, MemoryUtil.memASCII(pCmdlineA))) {
            throw new RuntimeException("Sanity check failed, the command line arguments did not appear to change");
        }

        ACTIVE_COMMAND_LINE_HOOK = new CommandLineHook(cmdline, cmdlineA, buffer, bufferA);
    }

    public static void resetCommandLine() {
        if (ACTIVE_COMMAND_LINE_HOOK != null) {
            ACTIVE_COMMAND_LINE_HOOK.uninstall();
            ACTIVE_COMMAND_LINE_HOOK = null;
        }
    }

    private static class CommandLineHook {
        private final String cmdline;
        private final String cmdlineA;
        private final ByteBuffer cmdlineBuf;
        private final ByteBuffer cmdlineBufA;

        private boolean active = true;

        private CommandLineHook(String cmdline, String cmdlineA, ByteBuffer cmdlineBuf, ByteBuffer cmdlineBufA) {
            this.cmdline = cmdline;
            this.cmdlineA = cmdlineA;
            this.cmdlineBuf = cmdlineBuf;
            this.cmdlineBufA = cmdlineBufA;
        }

        public void uninstall() {
            if (!this.active) {
                throw new IllegalStateException("Hook was already uninstalled");
            }

            MemoryUtil.memUTF16(this.cmdline, true, this.cmdlineBuf);
            MemoryUtil.memASCII(this.cmdlineA, true, this.cmdlineBufA);

            this.active = false;
        }
    }
}
