package dev.hekzory.whitehour.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.hekzory.whitehour.Phase;
import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.illusion.Illusions;
import dev.hekzory.whitehour.world.ValleyWind;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.CommonColors;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;

/** Integrates a participating medium up to the first visible surface, before the hand and HUD. */
public final class FogRenderer {
    private static final int MAX_LANTERNS = WardShadows.MAX_LIGHTS;
    private static final int UNIFORM_BYTES = (4 + 19 + 2 + 17 + 2 * ColdPane.LIMIT + MAX_LANTERNS + 3 * LocalLights.LIMIT) * 16;
    private static final Identifier SHADER = Identifier.fromNamespaceAndPath("whitehour", "core/valley");
    private static final RenderPassLayout GRID_LAYOUT =
            RenderPassLayout.simple("White Hour integration", GpuFormat.RGBA16_FLOAT);
    private static final RenderPipeline GRID = pipeline(true, -1);
    private static final RenderPipeline COMPOSITE = pipeline(false, -1);
    private static final DensityField density = new DensityField(SHADER);
    private static final WhiteoutPipelines whiteout = new WhiteoutPipelines();
    private static GpuDevice owner;
    private static GpuTextureView grid;

    static RenderPipeline pipeline(boolean integrate, int variant) {
        var uniforms = BindGroupLayout.builder()
                .withUniform("Volume", UniformType.UNIFORM_BUFFER)
                .withUniform("SceneDepth", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("Noise", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("Roof", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("Currents", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("WardDepth", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("Density", UniformType.COMBINED_IMAGE_SAMPLER);
        String path = integrate ? "pipeline/grid" : "pipeline/valley";
        if (variant >= 0) path += "_whiteout_" + variant;
        var pipeline = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("whitehour", path))
                .withVertexShader(SHADER)
                .withFragmentShader(SHADER)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withCull(false);
        if (variant >= 0) pipeline.withShaderDefine("WHITEOUT_WARDS", variant);
        if (integrate) {
            pipeline.withShaderDefine("INTEGRATE_GRID").withColorTargetState(ColorTargetState.DEFAULT);
        } else {
            uniforms.withUniform("Grid", UniformType.COMBINED_IMAGE_SAMPLER)
                    .withUniform("GlassCells", UniformType.COMBINED_IMAGE_SAMPLER);
            pipeline.withColorTargetState(new ColorTargetState(
                    Optional.of(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA), ColorTargetState.WRITE_COLOR));
        }
        return pipeline.withBindGroupLayout(uniforms.build()).build();
    }

    private static void closeGrid() {
        if (grid == null) return;
        var texture = grid.texture();
        grid.close();
        texture.close();
        grid = null;
    }

    private static void ensureGrid(GpuDevice device, GpuTextureView depth) {
        int width = (depth.getWidth(0) + 1) / 2;
        int height = (depth.getHeight(0) + 1) / 2;
        if (grid != null && grid.getWidth(0) == width && grid.getHeight(0) == height) return;
        closeGrid();
        grid = device.createTextureView(device.createTexture("White Hour integration",
                GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA16_FLOAT, width, height, 1, 1));
    }

    private static GpuTexture noise;
    private static GpuTextureView noiseView;
    private static final FieldTexture terrain = new FieldTexture("White Hour terrain", GpuFormat.RGBA8_UNORM,
            RoofMap.SIDE, RoofMap.SIDE);
    private static final FieldTexture currents = new FieldTexture("White Hour airflow", GpuFormat.RGBA8_UNORM,
            RoofMap.SIDE, RoofMap.SIDE);
    private static final FieldTexture glass = new FieldTexture("White Hour stained windows", GpuFormat.RGBA8_UNORM,
            GlassDepth.WIDTH, GlassDepth.HEIGHT);
    private static final FieldTexture shadows = new FieldTexture("White Hour ward shadows", GpuFormat.RGBA8_UNORM,
            WardShadows.WIDTH, WardShadows.HEIGHT);

    private FogRenderer() {}

    public record Diagnostics(boolean shaderPack, int wards, int lights) {}

    public static Diagnostics diagnostics() {
        var air = Atmosphere.current();
        return new Diagnostics(ShaderPacks.active(), air == null ? 0 : air.wards().size(),
                air == null ? 0 : air.lights().size());
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(Atmosphere::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            Atmosphere.clear();
            TerrainSections.disconnect();
        });
        // The first asset reload completes after CLIENT_STARTED. Warm up during
        // world entry so the initial reload cannot throw the compiled programs away.
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) ->
                prepare(RenderSystem.getDevice(), ShaderPacks.active()));
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(SHADER,
                (ResourceManagerReloadListener) resources -> {
                    whiteout.close();
                    if (owner != null) prepare(RenderSystem.getDevice(), ShaderPacks.active());
                });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> release());
    }

    private static void prepare(GpuDevice device, boolean shaderPack) {
        if (owner != device) {
            if (owner != null) release();
            owner = device;
        }
        whiteout.prepare(device, shaderPack, GRID_LAYOUT);
    }

    private static void release() {
        whiteout.close();
        if (noiseView != null) noiseView.close();
        if (noise != null) noise.close();
        closeGrid();
        density.close();
        terrain.close();
        currents.close();
        shadows.close();
        glass.close();
        noiseView = null;
        noise = null;
        owner = null;
    }

    private record Frame(Atmosphere air, WaveMotion wave, RoomMist room, float strength, MistHorizon horizon) {}
    private static Frame frame;

    /** Freeze the same atmosphere for terrain submission and the later composite. */
    public static void begin(GameRenderer renderer) {
        TerrainSections.reset();
        frame = null;
        Atmosphere air = Atmosphere.current();
        if (air == null) return;
        WaveMotion wave = ClientFog.motion();
        if (wave.strength() <= 0 && ClientFog.afterglow() <= 0 && !air.surveying()) return;
        TerrainSections.skip(TerrainSections.Status.CAMERA);
        if (ShaderPacks.shadows()) return;

        LevelRenderState level = renderer.gameRenderState().levelRenderState;
        CameraRenderState camera = level.cameraRenderState;
        if (!camera.initialized || camera.isPanoramicMode || camera.entityRenderState.doesMobEffectBlockSky
                || (camera.fogType != FogType.NONE && camera.fogType != FogType.ATMOSPHERIC)) return;

        if (renderer.mainRenderTarget().getDepthTextureView() == null) return;
        float strength = air.terrain() == null ? 0 : wave.strength(level.worldPartialTicks);
        var room = air.room().sample(air.priorRoom(), level.worldPartialTicks);
        var horizon = MistHorizon.at(ClientFog.visibilityBlocks(), ClientFog.ceiling(), ClientFog.denseBelow(),
                strength, camera.pos.y);
        frame = new Frame(air, wave, room, strength, horizon);
        if (camera.isFrustumCaptured) return;
        if (room.fill() == 1 && room.plume() == 0) TerrainSections.begin(horizon, camera.pos, air);
        else TerrainSections.skip(TerrainSections.Status.SHELTER);
    }

    public static void render(GameRenderer renderer) {
        TerrainSections.finish();
        Frame current = frame;
        frame = null;
        if (current == null) return;
        var air = current.air();
        var room = current.room();
        float strength = current.strength();
        var wave = current.wave();
        LevelRenderState level = renderer.gameRenderState().levelRenderState;
        CameraRenderState camera = level.cameraRenderState;
        RenderTarget target = renderer.mainRenderTarget();
        var depth = target.getDepthTextureView();
        if (depth == null) return;

        GpuDevice device = RenderSystem.getDevice();
        boolean shaderPack = ShaderPacks.active();
        prepare(device, shaderPack);
        var variant = whiteout.select(wave.phase(), air.wards().size());
        CommandEncoder encoder = device.createCommandEncoder();
        if (noiseView == null) createNoise(device, encoder);
        var roofView = terrain.upload(air.terrain() == null ? null : air.terrain().heights(), device, encoder);
        var flowView = currents.upload(air.terrain() == null ? null : air.terrain().currents(), device, encoder);
        var glassView = glass.upload(air.glass() == null ? null : air.glass().cells(), device, encoder);
        var shadowView = shadows.upload(air.shadows().depths(), device, encoder);

        // Until a room fills, each ray needs its own first outdoor interval
        // for lighting. Once full, the grid can integrate the inlet as well.
        // Keep the native horizon and its dither at the crest.
        int ceiling = ClientFog.ceiling();
        boolean share = strength > 0 && room.fill() == 1
                && ceiling - camera.pos.y >= 0.5 * (ceiling - ClientFog.denseBelow());
        if (share) ensureGrid(device, depth);
        var map = air.terrain();
        FieldFrame field = strength > 0 && camera.pos.y < ceiling + 28 && map != null
                ? FieldFrame.at(camera.pos, FieldFrame.sampleTick(level.gameTime, level.worldPartialTicks),
                        ClientFog.pattern(), ClientFog.windSeed(),
                        map.continuity()) : null;
        int alignment = device.getDeviceInfo().limits().minUniformOffsetAlignment();
        GpuBufferSlice parameters;
        try (var mapped = encoder.transientMemory().allocateGpuMapped(UNIFORM_BYTES, alignment, GpuBuffer.USAGE_UNIFORM)) {
            var buffer = mapped.data();
            writeParameters(buffer, level, strength, wave, room, air, share ? depth : null, field, current.horizon(), shaderPack);
            parameters = mapped.slice();
        }

        var volume = density.update(field, level.worldPartialTicks, device, encoder, parameters, noiseView, roofView, flowView);
        if (share) draw(encoder, parameters, grid, depth, roofView, flowView, shadowView, volume, null, null, variant);
        draw(encoder, parameters, target.getColorTextureView(), depth, roofView, flowView, shadowView, volume,
                share ? grid : noiseView, glassView, variant);
        if (strength > 0) Illusions.composited(camera, level.worldPartialTicks);
    }

    private static void draw(CommandEncoder encoder, GpuBufferSlice parameters, GpuTextureView color,
                             GpuTextureView depth, GpuTextureView roofView, GpuTextureView flowView, GpuTextureView shadowView,
                             GpuTextureView volume, GpuTextureView samples, GpuTextureView glassView,
                             WhiteoutPipelines.Pair variant) {
        boolean integrate = samples == null;
        var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        try (var pass = encoder.createRenderPass(() -> integrate ? "White Hour integration" : "White Hour valley fog",
                integrate ? GRID_LAYOUT : RenderPassLayouts.COLOR_ONLY, color)) {
            pass.setPipeline(variant == null
                    ? RenderSystem.getCompiledPipeline(integrate ? GRID : COMPOSITE, pass.activeSubpass())
                    : variant.pass(integrate));
            if (!integrate) {
                pass.setUniform("Grid", samples, nearest);
                pass.setUniform("GlassCells", glassView, nearest);
            }
            pass.setUniform("Projection", RenderSystem.getProjectionMatrixBuffer());
            pass.setUniform("Volume", parameters);
            pass.setUniform("SceneDepth", depth, nearest);
            pass.setUniform("Noise", noiseView, RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR));
            pass.setUniform("Roof", roofView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("Currents", flowView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("WardDepth", shadowView, nearest);
            pass.setUniform("Density", volume, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.draw(3, 1, 0, 0);
        }
    }

    private static void writeParameters(ByteBuffer data, LevelRenderState level, float strength,
                                        WaveMotion wave, RoomMist room, Atmosphere air, GpuTextureView sharedDepth,
                                        FieldFrame field, MistHorizon horizon, boolean shaderPack) {
        CameraRenderState camera = level.cameraRenderState;
        var pos = camera.pos;
        RoofMap map = air.terrain();
        List<BlockPos> lights = air.wards();
        int count = Math.min(lights.size(), MAX_LANTERNS);
        // Keep sub-block precision far from spawn. Noise repeats every 128 cells of 16 blocks.
        double tick = (level.gameTime & 2097151) + (double) level.worldPartialTicks;
        camera.viewRotationMatrix.get(0, data);
        data.position(64);
        data.putFloat((float) (pos.x % 2048)).putFloat((float) pos.y).putFloat((float) (pos.z % 2048))
                .putFloat(shaderPack ? 1 : 0);
        data.putFloat(ClientFog.ceiling()).putFloat(ClientFog.denseBelow()).putFloat(strength).putFloat(ClientFog.exposure());
        float angle = level.skyRenderState.sunAngle;
        data.putFloat((float) -Math.sin(angle)).putFloat((float) Math.cos(angle));
        data.putFloat(level.skyRenderState.rainBrightness).putFloat(ClientFog.disorientation());
        data.putFloat(ClientFog.quality()).putFloat(1 - room.fill());
        data.putFloat(count).putFloat(air.radius());
        data.putFloat(map == null ? 0 : (float) (pos.x - map.x()));
        data.putFloat(map == null ? 0 : (float) (pos.y - map.y()));
        data.putFloat(map == null ? 0 : (float) (pos.z - map.z())).putFloat(ClientFog.visibilityBlocks());
        var trail = Illusions.passerby();
        if (trail == null) {
            data.putFloat(0).putFloat(0).putFloat(0).putFloat(-1);
            data.putFloat(0).putFloat(0).putFloat(0).putFloat(0);
        } else {
            Vec3 start = trail.start().subtract(pos);
            Vec3 step = trail.stride();
            data.putFloat((float) start.x).putFloat((float) start.y).putFloat((float) start.z)
                    .putFloat(trail.age(level.worldPartialTicks));
            data.putFloat((float) step.x).putFloat((float) step.y).putFloat((float) step.z)
                    .putFloat(trail.interval());
        }
        // Whole lattice periods on both axes prevent a jump when the clock wraps.
        var pattern = ClientFog.pattern();
        double angleWind = ValleyWind.angle(ClientFog.windSeed());
        double speed = switch (pattern) {
            case NORMAL -> Math.hypot(32, 16);
            case LOW -> 24;
            case WINDY -> 76;
            case STILL -> 4;
            case DEEP -> 29;
        };
        double dx = Math.round(speed * Math.cos(angleWind));
        double dz = Math.round(speed * Math.sin(angleWind));
        data.putFloat(drift(tick, dx)).putFloat(drift(tick, dz));
        data.putFloat(pattern.ordinal()).putFloat(air.lights().size());
        data.putFloat(air.forest()).putFloat(air.coast()).putFloat(air.flash()).putFloat(air.surveying() ? air.directWards() : 0);
        Vec3 mouth = room.opening() == null ? Vec3.ZERO : Vec3.atCenterOf(room.opening()).subtract(pos);
        data.putFloat((float) mouth.x).putFloat((float) mouth.y).putFloat((float) mouth.z).putFloat(room.plume());
        float progress = wave.progress(level.worldPartialTicks);
        data.putFloat(wave.phase() == Phase.WARNING ? progress : -1);
        data.putFloat(wave.phase() == Phase.RETREAT ? progress : -1);
        data.putFloat(map != null && wave.phase() == Phase.CLEAR ? progress : 0);
        data.putFloat(room.plume() > 0 ? room.angle() : 0);
        data.putFloat(sharedDepth == null ? 0 : (float) grid.getWidth(0) / sharedDepth.getWidth(0));
        data.putFloat(sharedDepth == null ? 0 : (float) grid.getHeight(0) / sharedDepth.getHeight(0));
        // Whole wavelengths across the 2048-block wrap keep moving fronts continuous.
        data.putFloat(Math.round(15 * Math.cos(angleWind)) / 2048f);
        data.putFloat(Math.round(15 * Math.sin(angleWind)) / 2048f);
        data.putFloat(air.windows().size()).putFloat((float) ((tick % 256) / 256));
        data.putFloat(room.draft()).putFloat(room.floorDrop());
        for (var pane : air.windows()) {
            var face = pane.face().subtract(pos);
            data.putFloat((float) face.x).putFloat((float) face.y).putFloat((float) face.z);
            data.putFloat(pane.acrossX() ? 1 : 0);
            data.putFloat(pane.width()).putFloat(pane.height()).putFloat(0).putFloat(0);
        }
        data.position(data.position() + 32 * (ColdPane.LIMIT - air.windows().size()));
        for (int i = 0; i < count; i++) {
            var offset = Vec3.atCenterOf(lights.get(i)).subtract(pos);
            data.putFloat((float) offset.x).putFloat((float) offset.y).putFloat((float) offset.z);
            data.putFloat(air.shadows().supports()[i]);
        }
        data.position(data.position() + 16 * (MAX_LANTERNS - count));
        for (int i = 0; i < count; i++) {
            // Indirect volumes fall off before they leave the local light search.
            data.putFloat(i < air.directWards() ? 1 : LightBudget.range(Vec3.atCenterOf(lights.get(i)).subtract(pos)));
        }
        data.position(data.position() + 4 * (MAX_LANTERNS - count));
        for (LocalLights light : air.lights()) {
            var offset = light.center(level.worldPartialTicks).subtract(pos);
            data.putFloat((float) offset.x).putFloat((float) offset.y).putFloat((float) offset.z).putFloat(light.radius());
            var at = light.center();
            double phase = (3 * at.x + 2 * at.y + 5 * at.z + 2 * tick) * (Math.TAU / 32);
            // Enclosed lanterns burn steadily. Open flames waver on two time scales.
            float flicker = light.intensity() < 0 || light.radius() >= 2.6f ? 1 :
                    1 + 0.043f * (float) Math.sin(phase) + 0.025f * (float) Math.sin(phase * 2.75);
            data.putFloat(light.red()).putFloat(light.green()).putFloat(light.blue())
                    .putFloat(light.intensity(level.worldPartialTicks) * flicker);
            var axis = light.outward();
            data.putFloat((float) axis.x).putFloat((float) axis.z);
            data.putFloat(light.lastPulse() + (light.pulse() - light.lastPulse()) * level.worldPartialTicks).putFloat(0);
        }
        data.position(data.position() + 48 * (LocalLights.LIMIT - air.lights().size()));
        density.parameters(data, field, pos, level.worldPartialTicks);
        data.putFloat(horizon.end()).putFloat(horizon.amount()).putFloat(horizon.top()).putFloat(horizon.shoulder());
        double whole = field == null ? 0 : field.tick() & 2097151;
        data.putFloat(drift(whole, dx)).putFloat(drift(whole, dz));
        data.putFloat((float) dx / 16384).putFloat((float) dz / 16384);
        var cover = map != null && room.fill() == 0 && room.plume() == 0
                ? map.cover(pos.x, pos.y, pos.z) : null;
        if (cover == null) {
            data.putLong(0).putLong(0).putLong(0).putLong(0);
        } else {
            // Inset by half a texel for the four-column filter and by the
            // full vertical transition of openSky, plus a rounding margin.
            data.putFloat(cover.left() + 0.51f).putFloat(cover.near() + 0.51f);
            data.putFloat(cover.right() + 0.49f).putFloat(cover.far() + 0.49f);
            data.putFloat(cover.top() - 0.16f).putFloat(0).putLong(0);
        }
        var windows = air.glass();
        if (windows == null) {
            data.putLong(0).putLong(0);
        } else {
            data.putFloat((float) (pos.x - windows.x())).putFloat((float) (pos.y - windows.y()))
                    .putFloat((float) (pos.z - windows.z())).putFloat(1);
            for (var dye : DyeColor.VALUES) {
                int rgb = CommonColors.TEXTURE_TINT_COLORS.pick(dye);
                data.putFloat((rgb >> 16 & 255) / 255f).putFloat((rgb >> 8 & 255) / 255f)
                        .putFloat((rgb & 255) / 255f).putFloat(0);
            }
        }
    }

    private static float drift(double tick, double cycles) {
        return (float) ((tick * cycles / 2097152.0 % 1.0) * 128);
    }

    private static final class FieldTexture {
        final String label;
        final GpuFormat format;
        final int width;
        final int height;
        GpuTexture texture;
        GpuTextureView view;
        byte[] uploaded;

        FieldTexture(String label, GpuFormat format, int width, int height) {
            this.label = label;
            this.format = format;
            this.width = width;
            this.height = height;
        }

        GpuTextureView upload(byte[] bytes, GpuDevice device, CommandEncoder encoder) {
            if (bytes == null) return noiseView; // unused binding in clear weather or without wards
            if (texture == null) {
                texture = device.createTexture(label, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                        format, width, height, 1, 1);
                view = device.createTextureView(texture);
            }
            if (uploaded != bytes) {
                ByteBuffer data = encoder.transientMemory().allocateCpu(bytes.length, 1);
                encoder.writeToTexture(texture, data.put(bytes).flip(), 0, 0, 0, 0, width, height);
                uploaded = bytes;
            }
            return view;
        }

        void close() {
            if (view != null) view.close();
            if (texture != null) texture.close();
            view = null;
            texture = null;
            uploaded = null;
        }
    }

    // Adjacent vertical lattice slices in R and G give trilinear noise in a single bilinear fetch.
    private static void createNoise(GpuDevice device, CommandEncoder encoder) {
        int side = 128;
        byte[] lattice = new byte[side * side];
        new Random(0x74E11A).nextBytes(lattice);
        ByteBuffer data = ByteBuffer.allocateDirect(lattice.length * 2);
        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                data.put(lattice[y * side + x]);
                data.put(lattice[(y + 41) % side * side + (x + 19) % side]);
            }
        }
        noise = device.createTexture("White Hour lattice", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RG8_UNORM, side, side, 1, 1);
        encoder.writeToTexture(noise, data.flip(), 0, 0, 0, 0, side, side);
        noiseView = device.createTextureView(noise);
    }
}
