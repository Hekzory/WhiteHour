package dev.hekzory.whitehour.render;

import com.mojang.renderpearl.api.device.DeviceFeatures;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.device.DeviceLimits;
import com.mojang.renderpearl.api.device.DeviceType;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.device.HintsAndWorkarounds;
import dev.hekzory.whitehour.Phase;
import java.lang.reflect.Proxy;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WhiteoutPipelinesTest {
    private static final String ANV = "1.4.363 Intel open-source Mesa driver Mesa ";

    @Test void acceptsReleaseBranchesIncludingDistributionBuilds() {
        for (String version : new String[]{"25.3.0", "25.3.5-arch1.1", "26.0.6", "26.1.8", "26.2.7", "26.3.10"}) {
            assertTrue(WhiteoutPipelines.supportedMesa(ANV + version), version);
        }
    }

    @Test void acceptsFutureStableMesaBranchesWithoutAnUpperBound() {
        for (String version : new String[]{"25.10.0", "26.4.0", "27.0.0", "30.1.2-1ubuntu1"}) {
            assertTrue(WhiteoutPipelines.supportedMesa(ANV + version), version);
        }
        assertTrue(WhiteoutPipelines.supportedMesa("1.5.0 Intel open-source Mesa driver Mesa 27.1.0"));
        assertTrue(WhiteoutPipelines.supportedMesa("1.3.0 radv Mesa 27.0.0"));
    }

    @Test void rejectsUnsupportedOrUnknownMesaReleases() {
        for (String version : new String[]{"24.12.1", "25.2.7", "26.1.0-rc1", "26.3.0-devel",
                "27.0.0+git123", "28.1.0-RC2", "26.3", "26.x.0"}) {
            assertFalse(WhiteoutPipelines.supportedMesa(ANV + version), version);
        }
        assertFalse(WhiteoutPipelines.supportedMesa("1.4.363 Mesa RADV"));
        assertFalse(WhiteoutPipelines.supportedMesa(""));
        assertFalse(WhiteoutPipelines.supportedMesa(null));
    }

    @Test void failedProbeStaysOnGeneralPathUntilPackChangeOrReload() {
        var probes = new AtomicInteger();
        var gpu = (GpuDevice) Proxy.newProxyInstance(GpuDevice.class.getClassLoader(), new Class<?>[]{GpuDevice.class},
                (proxy, method, args) -> {
                    assertEquals("getDeviceInfo", method.getName());
                    if (probes.incrementAndGet() == 1) throw new IllegalStateException("Simulated probe failure");
                    return device(512, 1L << 32);
                });
        try (var shaders = new WhiteoutPipelines()) {
            for (int i = 0; i < 100; ++i) {
                shaders.prepare(gpu, false, null);
                assertNull(shaders.select(Phase.WHITEOUT, i % 2));
            }
            shaders.prepare(gpu, true, null);
            assertEquals(1, probes.get());
            shaders.prepare(gpu, false, null);
            assertEquals(2, probes.get());
            shaders.close();
            shaders.prepare(gpu, false, null);
            assertEquals(3, probes.get());
        }
    }

    @Test void checksArchitectureAndFormatLimits() {
        var device = device(16384, 1L << 32);
        assertTrue(WhiteoutPipelines.supported(device, "Linux", "amd64"));
        assertTrue(WhiteoutPipelines.supported(device, "Linux", "x86_64"));
        assertFalse(WhiteoutPipelines.supported(device, "Linux", "aarch64"));
        assertFalse(WhiteoutPipelines.supported(device, "Mac OS X", "amd64"));
        // RenderPearl rounds the supported side down to a power of two.
        // The 640-square density atlas needs the 1024 tier of RGBA16F.
        long bytes = 1024L * 1024 * 8;
        assertTrue(WhiteoutPipelines.supported(device(1024, bytes), "Linux", "amd64"));
        assertFalse(WhiteoutPipelines.supported(device(1023, bytes), "Linux", "amd64"));
        assertFalse(WhiteoutPipelines.supported(device(16384, bytes - 1), "Linux", "amd64"));
    }

    @Test void usesCoreFeaturesAcrossGraphicsDevicesAndOperatingSystems() {
        for (String os : new String[]{"Windows 10", "Windows 11", "Linux"}) {
            for (DeviceType type : new DeviceType[]{DeviceType.INTEGRATED, DeviceType.DISCRETE}) {
                for (String driver : new String[]{"1.3.296 NVIDIA 565", "1.4.305 AMD 25.3", "1.4.312 Intel 32",
                        "1.4.321 radv Mesa 25.3.0", ANV + "26.3.3"}) {
                    assertTrue(WhiteoutPipelines.supported(device(driver, "Vulkan", true, type), os, "amd64"), driver);
                }
            }
        }
    }

    @Test void unverifiedDevicesAndBackendsKeepTheGeneralShader() {
        for (var device : new DeviceInfo[]{
                device(ANV + "25.2.7", "Vulkan", true, DeviceType.INTEGRATED),
                device(ANV + "26.3.3", "Unknown", true, DeviceType.INTEGRATED),
                device("unknown", "Vulkan", true, DeviceType.DISCRETE),
                device("1.", "Vulkan", true, DeviceType.DISCRETE),
                device("4.6 (Core Profile) Mesa 26.3.3", "OpenGL", true, DeviceType.INTEGRATED),
                device(ANV + "26.3.3", "Vulkan", false, DeviceType.INTEGRATED),
                device(ANV + "26.3.3", "Vulkan", true, DeviceType.CPU)
        }) {
            assertFalse(WhiteoutPipelines.supported(device, "Linux", "amd64"), device.toString());
        }
    }

    private static DeviceInfo device(String driver, String backend, boolean zeroToOne, DeviceType type) {
        var base = device(16384, 1L << 32);
        return new DeviceInfo("GPU", "Vendor", driver, zeroToOne, backend, base.timestampPeriod(),
                base.limits(), base.features(), base.underlyingExtensions(), base.hintsAndWorkarounds(), type);
    }

    private static DeviceInfo device(int side, long allocation) {
        var limits = new DeviceLimits(16, 64, side, allocation, 2048, Integer.MAX_VALUE, 134217728);
        var features = new DeviceFeatures(false, true, true, true, false, true, true, true, true);
        return new DeviceInfo("GPU", "Vendor", ANV + "26.1.8", true, "Vulkan",
                52.083332f, limits, features, Set.of(), new HintsAndWorkarounds(false, false, false, false),
                DeviceType.INTEGRATED);
    }
}
