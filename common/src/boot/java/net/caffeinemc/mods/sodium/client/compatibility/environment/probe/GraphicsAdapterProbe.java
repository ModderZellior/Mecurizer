package net.caffeinemc.mods.sodium.client.compatibility.environment.probe;

import net.caffeinemc.mods.sodium.client.compatibility.environment.OsUtils;
import net.caffeinemc.mods.sodium.client.platform.windows.api.d3dkmt.D3DKMT;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class GraphicsAdapterProbe {
    private static final Logger LOGGER = LoggerFactory.getLogger("Sodium-GraphicsAdapterProbe");

    private static final Set<String> LINUX_PCI_CLASSES = Set.of(
            "0x030000",
            "0x030001",
            "0x030200",
            "0x038000"
    );

    private static List<? extends GraphicsAdapterInfo> ADAPTERS = List.of();

    public static void findAdapters() {
        LOGGER.info("Searching for graphics cards...");

        List<? extends GraphicsAdapterInfo> adapters;

        try {
            adapters = switch (OsUtils.getOs()) {
                case WIN -> findAdapters$Windows();
                case LINUX -> findAdapters$Linux();
                default -> null;
            };
        } catch (Exception e) {
            LOGGER.error("Failed to find graphics adapters!", e);
            return;
        }

        if (adapters == null) {
            return;
        } else if (adapters.isEmpty()) {
            LOGGER.warn("Could not find any graphics adapters! Probably the device is not on a bus we can probe, or " +
                    "there are no devices supporting 3D acceleration.");
        } else {
            for (var adapter : adapters) {
                LOGGER.info("Found graphics adapter: {}", adapter);
            }
        }

        ADAPTERS = adapters;
    }

    private static List<? extends GraphicsAdapterInfo> findAdapters$Windows() {
        return D3DKMT.findGraphicsAdapters();
    }

    private static List<? extends GraphicsAdapterInfo> findAdapters$Linux() {
        var results = new ArrayList<GraphicsAdapterInfo>();

        try (var devices = Files.list(Path.of("/sys/bus/pci/devices/"))) {
            Iterable<Path> devicesIter = devices::iterator;

            for (var devicePath : devicesIter) {
                var deviceClass = Files.readString(devicePath.resolve("class")).trim();

                if (!LINUX_PCI_CLASSES.contains(deviceClass)) {
                    continue;
                }

                var pciVendorId = Files.readString(devicePath.resolve("vendor")).trim();
                var pciDeviceId = Files.readString(devicePath.resolve("device")).trim();

                var adapterVendor = GraphicsAdapterVendor.fromPciVendorId(pciVendorId);
                var adapterName = getPciDeviceName$Linux(pciVendorId, pciDeviceId);

                if (adapterName == null) {
                    adapterName = "<unknown>";
                }

                var info = new GraphicsAdapterInfo.LinuxPciAdapterInfo(adapterVendor, adapterName, pciVendorId, pciDeviceId);
                results.add(info);
            }
        } catch (IOException ignored) {}

        return results;
    }

    private static @Nullable String getPciDeviceName$Linux(String vendorId, String deviceId) {
        var deviceFilter = vendorId.substring(2) + ":" + deviceId.substring(2);

        try {
            var process = Runtime.getRuntime()
                    .exec(new String[] { "lspci", "-vmm", "-d", deviceFilter });
            var result = process.waitFor();

            if (result != 0) {
                throw new IOException("lspci exited with error code: %s".formatted(result));
            }

            try (var reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;

                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("Device:")) {
                        return line.substring("Device:".length()).trim();
                    }
                }
            }

            throw new IOException("lspci did not return a device name");
        } catch (Throwable e) {
            LOGGER.warn("Failed to query PCI device name for %s:%s".formatted(vendorId, deviceId), e);
        }

        return null;
    }

    public static Collection<? extends GraphicsAdapterInfo> getAdapters() {
        if (ADAPTERS == null) {
            LOGGER.error("Graphics adapters not probed yet; returning an empty list.");
            return Collections.emptyList();
        }

        return ADAPTERS;
    }
}
