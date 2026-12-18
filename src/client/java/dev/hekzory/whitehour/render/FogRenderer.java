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
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.illusion.Illusions;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;

/** Integrates a participating medium up to the first visible surface, before the hand and HUD. */
public final class FogRenderer {
    private static final int MAX_LANTERNS = 8;
    private static final int UNIFORM_BYTES = (4 + 11 + MAX_LANTERNS + 2 * LocalLights.LIMIT) * 16;
    private static final Identifier SHADER = Identifier.fromNamespaceAndPath("whitehour", "core/valley");
    private static final RenderPipeline VOLUME = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("whitehour", "pipeline/valley"))
            .withVertexShader(SHADER)
            .withFragmentShader(SHADER)
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayout.builder()
                    .withUniform("Volume", UniformType.UNIFORM_BUFFER)
                    .withUniform("SceneDepth", UniformType.COMBINED_IMAGE_SAMPLER)
                    .withUniform("Noise", UniformType.COMBINED_IMAGE_SAMPLER)
                    .withUniform("Roof", UniformType.COMBINED_IMAGE_SAMPLER)
                    .withUniform("WardDepth", UniformType.COMBINED_IMAGE_SAMPLER)
                    .build())
            .withColorTargetState(new ColorTargetState(
                    Optional.of(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA), ColorTargetState.WRITE_COLOR))
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withCull(false)
            .build();

    private static GpuTexture noise;
    private static GpuTextureView noiseView;
    private static final FieldTexture terrain = new FieldTexture("White Hour terrain", GpuFormat.RGBA8_UNORM,
            RoofMap.SIDE, RoofMap.SIDE);
    private static final FieldTexture shadows = new FieldTexture("White Hour ward shadows", GpuFormat.RGBA8_UNORM,
            WardShadows.WIDTH, WardShadows.HEIGHT);

    private FogRenderer() {}

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(Atmosphere::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> Atmosphere.clear());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            if (noiseView != null) noiseView.close();
            if (noise != null) noise.close();
            terrain.close();
            shadows.close();
            noiseView = null;
            noise = null;
        });
    }

    public static void render(GameRenderer renderer) {
        float strength = ClientFog.strength();
        Atmosphere air = Atmosphere.current();
        if (air == null || (strength <= 0 && ClientFog.afterglow() <= 0 && !air.surveying())) return;
        if (ShaderPacks.shadows()) return;
        if (air.terrain() == null) strength = 0;

        LevelRenderState level = renderer.gameRenderState().levelRenderState;
        CameraRenderState camera = level.cameraRenderState;
        if (!camera.initialized || camera.isPanoramicMode || camera.entityRenderState.doesMobEffectBlockSky
                || (camera.fogType != FogType.NONE && camera.fogType != FogType.ATMOSPHERIC)) return;

        RenderTarget target = renderer.mainRenderTarget();
        if (target.getDepthTextureView() == null) return;

        GpuDevice device = RenderSystem.getDevice();
        CommandEncoder encoder = device.createCommandEncoder();
        if (noiseView == null) createNoise(device, encoder);
        var roofView = terrain.upload(air.terrain() == null ? null : air.terrain().heights(), device, encoder);
        var shadowView = shadows.upload(air.shadows(), device, encoder);
        int alignment = device.getDeviceInfo().limits().minUniformOffsetAlignment();
        GpuBufferSlice parameters;
        try (var mapped = encoder.transientMemory().allocateGpuMapped(UNIFORM_BYTES, alignment, GpuBuffer.USAGE_UNIFORM)) {
            writeParameters(mapped.data(), level, strength, air);
            parameters = mapped.slice();
        }

        // Reading the scene depth is safe because it isn't attached to this color-only pass.
        try (var pass = encoder.createRenderPass(() -> "White Hour valley fog",
                RenderPassLayouts.COLOR_ONLY, target.getColorTextureView())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(VOLUME, pass.activeSubpass()));
            pass.setUniform("Projection", RenderSystem.getProjectionMatrixBuffer());
            pass.setUniform("Volume", parameters);
            pass.setUniform("SceneDepth", target.getDepthTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.setUniform("Noise", noiseView, RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR));
            pass.setUniform("Roof", roofView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("WardDepth", shadowView,
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.draw(3, 1, 0, 0);
        }
    }

    private static void writeParameters(ByteBuffer data, LevelRenderState level, float strength, Atmosphere air) {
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
                .putFloat(ShaderPacks.active() ? 1 : 0);
        data.putFloat(ClientFog.ceiling()).putFloat(ClientFog.denseBelow()).putFloat(strength).putFloat(ClientFog.exposure());
        float angle = level.skyRenderState.sunAngle;
        data.putFloat((float) -Math.sin(angle)).putFloat((float) Math.cos(angle));
        data.putFloat(level.skyRenderState.rainBrightness).putFloat(ClientFog.disorientation());
        data.putFloat(ClientFog.quality()).putFloat(1 - air.room().fill());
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
        double angleWind = Math.atan2(1, 2) + ClientFog.windSeed() * Math.TAU / 65536;
        double speed = switch (pattern) {
            case NORMAL -> Math.hypot(32, 16);
            case LOW -> 24;
            case WINDY -> 76;
            case STILL -> 4;
            case DEEP -> 29;
        };
        data.putFloat(drift(tick, speed * Math.cos(angleWind))).putFloat(drift(tick, speed * Math.sin(angleWind)));
        data.putFloat(pattern.ordinal()).putFloat(air.lights().size());
        data.putFloat(air.forest()).putFloat(air.coast()).putFloat(air.flash()).putFloat(air.surveying() ? 1 : 0);
        var room = air.room();
        Vec3 mouth = room.opening() == null ? Vec3.ZERO : Vec3.atCenterOf(room.opening()).subtract(pos);
        data.putFloat((float) mouth.x).putFloat((float) mouth.y).putFloat((float) mouth.z).putFloat(room.plume());
        data.putFloat(ClientFog.warningProgress()).putFloat(ClientFog.retreatProgress());
        data.putFloat(ClientFog.afterglow()).putFloat(room.plume() > 0 ? room.angle() : 0);
        for (int i = 0; i < count; i++) {
            var offset = Vec3.atCenterOf(lights.get(i)).subtract(pos);
            data.putFloat((float) offset.x).putFloat((float) offset.y).putFloat((float) offset.z).putFloat(0f);
        }
        data.position(data.position() + 16 * (MAX_LANTERNS - count));
        for (LocalLights light : air.lights()) {
            var offset = light.center(level.worldPartialTicks).subtract(pos);
            data.putFloat((float) offset.x).putFloat((float) offset.y).putFloat((float) offset.z).putFloat(light.radius());
            var at = light.center();
            double phase = (3 * at.x + 2 * at.y + 5 * at.z + 2 * tick) * (Math.TAU / 32);
            // Enclosed lanterns burn steadily. Open flames waver on two time scales.
            float flicker = light.intensity() < 0 || light.radius() >= 2.6f ? 1 :
                    1 + 0.043f * (float) Math.sin(phase) + 0.025f * (float) Math.sin(phase * 2.75);
            data.putFloat(light.red()).putFloat(light.green()).putFloat(light.blue()).putFloat(light.intensity() * flicker);
        }
    }

    private static float drift(double tick, double cycles) {
        return (float) ((tick * Math.round(cycles) / 2097152.0 % 1.0) * 128);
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
