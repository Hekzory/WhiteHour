package dev.hekzory.whitehour.render;

import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.device.DeviceType;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import dev.hekzory.whitehour.Phase;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

/** Render-thread specializations of the same march. Keep the entire pair or use the general shader. */
final class WhiteoutPipelines implements AutoCloseable {
    // RenderPearl includes the API version and driver build in the same string.
    private static final Pattern VULKAN = Pattern.compile("1\\.\\d+\\.\\d+ .+");
    private static final Pattern MESA = Pattern.compile(
            ".*\\bMesa (\\d{1,9})\\.(\\d{1,9})\\.\\d+"
                    + "(?:[-+](?!(?i:rc|devel|git|alpha|beta))\\S+)?");

    record Pair(CompiledRenderPipeline grid, CompiledRenderPipeline composite) {
        CompiledRenderPipeline pass(boolean integrate) { return integrate ? grid : composite; }
    }

    private final Pair[] variants = new Pair[2];
    private boolean attempted;

    Pair select(Phase phase, int wards) {
        if (phase != Phase.WHITEOUT || wards < 0) return null;
        // A single program handles every positive count, including overlapping wards.
        return variants[wards == 0 ? 0 : 1];
    }

    // Both passes use the existing formats. Gathers without offsets are core
    // Vulkan operations. The GLSL compiler must also accept both required
    // extensions before the pair can be used.
    static boolean supported(DeviceInfo info, String os, String arch) {
        String driver = info.driverInfo();
        if (driver == null || !info.isZZeroToOne()) return false;
        if (!os.equals("Linux") && !os.startsWith("Windows ")) return false;
        if (!arch.equals("amd64") && !arch.equals("x86_64")) return false;
        if (info.type() != DeviceType.INTEGRATED && info.type() != DeviceType.DISCRETE) return false;
        if (!"Vulkan".equals(info.backendName()) || !VULKAN.matcher(driver).matches()) return false;
        return (!driver.contains("Mesa") || supportedMesa(driver))
                && info.limits().maxTextureSizeForFormat(GpuFormat.RGBA8_UNORM) >= RoofMap.SIDE
                && info.limits().maxTextureSizeForFormat(GpuFormat.RGBA16_FLOAT) >= DensityField.SIDE;
    }

    static boolean supportedMesa(String driver) {
        if (driver == null) return false;
        var version = MESA.matcher(driver);
        if (!version.matches()) return false;
        int major = Integer.parseInt(version.group(1));
        int minor = Integer.parseInt(version.group(2));
        return major > 25 || major == 25 && minor >= 3;
    }

    void prepare(GpuDevice device, boolean shaderPack, RenderPassLayout grid) {
        if (shaderPack) {
            if (attempted) close();
            return;
        }
        if (attempted) return;
        attempted = true;
        try {
            if (!supported(device.getDeviceInfo(), System.getProperty("os.name"), System.getProperty("os.arch"))) return;
            // Compile both variants up front so crossing a ward never compiles a shader.
            var resources = Minecraft.getInstance().getResourceManager();
            try (var source = new Sources(resources, ShaderManager.listAllIncludes(resources))) {
                for (int i = 0; i < variants.length; ++i) {
                    var first = compile(source, grid, true, i);
                    try {
                        variants[i] = new Pair(first, compile(source, RenderPassLayouts.COLOR_ONLY, false, i));
                    } catch (RuntimeException | LinkageError e) {
                        discard(first);
                        throw e;
                    }
                }
            }
            LogUtils.getLogger().info("White Hour whiteout shaders ready for {}", device.getDeviceInfo().name());
        } catch (RuntimeException | LinkageError e) {
            release();
            LogUtils.getLogger().warn("White Hour will use the general fog shader", e);
        }
    }

    private static CompiledRenderPipeline compile(ShaderSource source, RenderPassLayout layout,
                                                   boolean integrate, int variant) {
        var pipeline = FogRenderer.pipeline(integrate, variant);
        var result = RenderSystem.getPipelineBuilder().compilePipeline(pipeline, layout.subpass(0), source).finishCompile();
        if (result == null) throw new IllegalStateException("Cannot compile " + pipeline.getLocation());
        return result;
    }

    private static void discard(CompiledRenderPipeline pass) {
        try {
            pass.close();
        } catch (RuntimeException | LinkageError e) {
            // A lost device must not prevent retiring the remaining programs.
            LogUtils.getLogger().warn("Cannot release a White Hour whiteout shader", e);
        }
    }

    private void release() {
        for (int i = 0; i < variants.length; ++i) {
            var pair = variants[i];
            if (pair == null) continue;
            variants[i] = null;
            discard(pair.grid);
            discard(pair.composite);
        }
    }

    @Override public void close() {
        release();
        attempted = false;
    }

    // A private compilation can be rolled back without closing a pipeline owned by the game.
    private record Sources(ResourceManager resources, Map<Identifier, CachedIncludeSource> includes) implements ShaderSource {
        @Override public String getShader(Identifier id, ShaderType type) {
            try {
                var file = new FileToIdConverter("shaders", type.getExtension()).idToFile(id);
                return resources.getResourceOrThrow(file).readAllAsString();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override public CachedIncludeSource getInclude(Identifier id) { return includes.get(id); }
        @Override public void close() { includes.values().forEach(CachedIncludeSource::close); }
    }
}
