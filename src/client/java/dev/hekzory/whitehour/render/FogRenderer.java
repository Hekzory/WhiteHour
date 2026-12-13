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
    private static final int UNIFORM_BYTES = (4 + 7 + MAX_LANTERNS) * 16;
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
                    .build())
            .withColorTargetState(new ColorTargetState(
                    Optional.of(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA), ColorTargetState.WRITE_COLOR))
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withCull(false)
            .build();

    private static GpuTexture noise;
    private static GpuTextureView noiseView;
    private static GpuTexture roof;
    private static GpuTextureView roofView;
    private static RoofMap uploaded;

    private FogRenderer() {}

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(RoofMap::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            if (noiseView != null) noiseView.close();
            if (noise != null) noise.close();
            if (roofView != null) roofView.close();
            if (roof != null) roof.close();
            noiseView = null;
            noise = null;
            roofView = null;
            roof = null;
            uploaded = null;
        });
    }

    public static void render(GameRenderer renderer) {
        float strength = ClientFog.strength();
        if (strength <= 0) return;

        LevelRenderState level = renderer.gameRenderState().levelRenderState;
        CameraRenderState camera = level.cameraRenderState;
        if (!camera.initialized || camera.isPanoramicMode || camera.entityRenderState.doesMobEffectBlockSky
                || (camera.fogType != FogType.NONE && camera.fogType != FogType.ATMOSPHERIC)) return;

        RenderTarget target = renderer.mainRenderTarget();
        if (target.getDepthTextureView() == null) return;

        GpuDevice device = RenderSystem.getDevice();
        CommandEncoder encoder = device.createCommandEncoder();
        if (noiseView == null) createNoise(device, encoder);
        RoofMap map = RoofMap.current();
        if (map != null && map != uploaded) uploadRoof(map, device, encoder);
        int alignment = device.getDeviceInfo().limits().minUniformOffsetAlignment();
        GpuBufferSlice parameters;
        try (var mapped = encoder.transientMemory().allocateGpuMapped(UNIFORM_BYTES, alignment, GpuBuffer.USAGE_UNIFORM)) {
            writeParameters(mapped.data(), level, strength, map);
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
            pass.setUniform("Roof", map == null ? noiseView : roofView,
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.draw(3, 1, 0, 0);
        }
    }

    private static void writeParameters(ByteBuffer data, LevelRenderState level, float strength, RoofMap map) {
        CameraRenderState camera = level.cameraRenderState;
        var pos = camera.pos;
        List<BlockPos> lights = ClientFog.lanterns();
        int count = Math.min(lights.size(), MAX_LANTERNS);
        // Keep sub-block precision far from spawn. Noise repeats every 128 cells of 16 blocks.
        float wind = ((level.gameTime & 131071) + level.worldPartialTicks) / 131072f;
        camera.viewRotationMatrix.get(0, data);
        data.position(64);
        data.putFloat((float) (pos.x % 2048)).putFloat((float) pos.y).putFloat((float) (pos.z % 2048)).putFloat(wind);
        data.putFloat(ClientFog.ceiling()).putFloat(ClientFog.denseBelow()).putFloat(strength).putFloat(ClientFog.exposure());
        float angle = level.skyRenderState.sunAngle;
        data.putFloat((float) -Math.sin(angle)).putFloat((float) Math.cos(angle));
        data.putFloat(level.skyRenderState.rainBrightness).putFloat(ClientFog.disorientation());
        data.putFloat(ClientFog.quality()).putFloat(map == null ? 0f : 1f);
        data.putFloat(count).putFloat(ClientFog.lanternRadius());
        data.putFloat(map == null ? 0f : (float) (pos.x - map.x()));
        data.putFloat(map == null ? 0f : (float) (pos.y - map.y()));
        data.putFloat(map == null ? 0f : (float) (pos.z - map.z())).putFloat(ClientFog.visibilityBlocks());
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
        for (int i = 0; i < count; i++) {
            var offset = Vec3.atCenterOf(lights.get(i)).subtract(pos);
            data.putFloat((float) offset.x).putFloat((float) offset.y).putFloat((float) offset.z).putFloat(0f);
        }
    }

    private static void uploadRoof(RoofMap map, GpuDevice device, CommandEncoder encoder) {
        int side = RoofMap.SIDE;
        if (roof == null) {
            roof = device.createTexture("White Hour roofs", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.R8_UNORM, side, side, 1, 1);
            roofView = device.createTextureView(roof);
        }
        ByteBuffer data = encoder.transientMemory().allocateCpu(side * side, 1);
        encoder.writeToTexture(roof, data.put(map.heights()).flip(), 0, 0, 0, 0, side, side);
        uploaded = map;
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
