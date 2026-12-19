package dev.hekzory.whitehour.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.nio.ByteBuffer;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

/** Two world-space density volumes, each packed as 8 by 4 horizontal slices. */
final class DensityField implements AutoCloseable {
    private static final int SIDE = 8 * 80;
    private static final RenderPassLayout LAYOUT =
            RenderPassLayout.simple("White Hour density", GpuFormat.RGBA16_FLOAT);
    private final RenderPipeline pipeline;
    private GpuTextureView current;
    private FieldFrame frame;

    DensityField(Identifier shader) {
        var uniforms = BindGroupLayout.builder()
                .withUniform("Volume", UniformType.UNIFORM_BUFFER)
                .withUniform("Noise", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("Roof", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("Currents", UniformType.COMBINED_IMAGE_SAMPLER);
        pipeline = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("whitehour", "pipeline/density"))
                .withVertexShader(shader).withFragmentShader(shader)
                .withShaderDefine("BUILD_FIELD")
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(uniforms.build())
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(ColorTargetState.DEFAULT)
                .withCull(false).build();
    }

    private static GpuTextureView create(GpuDevice device) {
        return device.createTextureView(device.createTexture("White Hour density",
                GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA16_FLOAT, SIDE, SIDE, 1, 1));
    }

    void parameters(ByteBuffer data, FieldFrame next, Vec3 eye) {
        if (next == null) {
            data.putLong(0).putLong(0);
        } else {
            data.putFloat((float) (eye.x - next.x())).putFloat((float) (eye.y - next.y()))
                    .putFloat((float) (eye.z - next.z())).putFloat(1);
        }
        data.putLong(0).putLong(0);
    }

    GpuTextureView update(FieldFrame next, GpuDevice device, CommandEncoder encoder, GpuBufferSlice parameters,
                          GpuTextureView noise, GpuTextureView roof, GpuTextureView currents) {
        if (next == null) {
            frame = null;
            return noise;
        }
        if (next.equals(frame)) return current;
        if (current == null) current = create(device);
        var linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        try (var pass = encoder.createRenderPass(() -> "White Hour density", LAYOUT, current)) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
            pass.setUniform("Projection", RenderSystem.getProjectionMatrixBuffer());
            pass.setUniform("Volume", parameters);
            pass.setUniform("Noise", noise, RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR));
            pass.setUniform("Roof", roof, linear);
            pass.setUniform("Currents", currents, linear);
            pass.draw(3, 1, 0, 0);
        }
        frame = next;
        return current;
    }

    @Override public void close() {
        if (current != null) {
            var texture = current.texture();
            current.close();
            texture.close();
        }
        current = null;
        frame = null;
    }
}
