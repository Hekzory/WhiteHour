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
    static final int SIDE = 8 * 80;
    private static final RenderPassLayout LAYOUT =
            RenderPassLayout.simple("White Hour density", GpuFormat.RGBA16_FLOAT);
    private final RenderPipeline pipeline;
    private final RenderPipeline resolve;
    private GpuTextureView current;
    private GpuTextureView previous;
    private GpuTextureView display;
    private FieldFrame frame;
    private FieldFrame prior;
    private float resolvedAt = -1;

    DensityField(Identifier shader) {
        pipeline = pipeline(shader, false);
        resolve = pipeline(shader, true);
    }

    private static RenderPipeline pipeline(Identifier shader, boolean interpolate) {
        var uniforms = BindGroupLayout.builder()
                .withUniform("Volume", UniformType.UNIFORM_BUFFER)
                .withUniform("Previous", UniformType.COMBINED_IMAGE_SAMPLER);
        if (interpolate) {
            uniforms.withUniform("Density", UniformType.COMBINED_IMAGE_SAMPLER);
        } else {
            uniforms.withUniform("Noise", UniformType.COMBINED_IMAGE_SAMPLER)
                    .withUniform("Roof", UniformType.COMBINED_IMAGE_SAMPLER)
                    .withUniform("Currents", UniformType.COMBINED_IMAGE_SAMPLER);
        }
        return RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("whitehour",
                        interpolate ? "pipeline/resolve" : "pipeline/density"))
                .withVertexShader(shader).withFragmentShader(shader)
                .withShaderDefine(interpolate ? "BLEND_FIELD" : "BUILD_FIELD")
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

    void parameters(ByteBuffer data, FieldFrame next, Vec3 eye, float fraction) {
        FieldFrame from = next == null ? null : next.history(frame, prior);
        if (next == null) {
            data.putLong(0).putLong(0);
        } else {
            data.putFloat((float) (eye.x - next.x())).putFloat((float) (eye.y - next.y()))
                    .putFloat((float) (eye.z - next.z())).putFloat(1 + next.previousWeight(from, fraction));
        }
        int elapsed = next == null ? 0 : next.elapsed(from);
        if (elapsed == 0) {
            data.putLong(0).putLong(0);
        } else {
            data.putFloat(next.x() - from.x()).putFloat(next.y() - from.y())
                    .putFloat(next.z() - from.z()).putFloat(elapsed);
        }
    }

    GpuTextureView update(FieldFrame next, float fraction, GpuDevice device, CommandEncoder encoder,
                          GpuBufferSlice parameters, GpuTextureView noise, GpuTextureView roof, GpuTextureView currents) {
        if (next == null) {
            prior = frame = null;
            return noise;
        }
        if (!next.equals(frame)) {
            FieldFrame from = next.history(frame, prior);
            advance(device, encoder, parameters, noise, roof, currents, from != frame);
            prior = from;
            frame = next;
            resolvedAt = -1;
        }
        if (frame.previousWeight(prior, fraction) == 0) return current;
        if (resolvedAt == fraction) return display;
        // Blend once per voxel rather than reading both volumes for every ray.
        // Never feed the interpolated result back into the simulation.
        if (display == null) display = create(device);
        var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        try (var pass = encoder.createRenderPass(() -> "White Hour temporal resolve", LAYOUT, display)) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(resolve, pass.activeSubpass()));
            pass.setUniform("Projection", RenderSystem.getProjectionMatrixBuffer());
            pass.setUniform("Volume", parameters);
            pass.setUniform("Density", current, nearest);
            pass.setUniform("Previous", previous, nearest);
            pass.draw(3, 1, 0, 0);
        }
        resolvedAt = fraction;
        return display;
    }

    private void advance(GpuDevice device, CommandEncoder encoder, GpuBufferSlice parameters,
                         GpuTextureView noise, GpuTextureView roof, GpuTextureView currents, boolean replay) {
        // A same-tick shift rewrites the prediction in place, always reading
        // from the previous tick. Only a new step swaps the two volumes.
        GpuTextureView input = replay ? previous : current;
        GpuTextureView output = replay ? current : previous != null ? previous : create(device);
        var linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        try (var pass = encoder.createRenderPass(() -> "White Hour density", LAYOUT, output)) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
            pass.setUniform("Projection", RenderSystem.getProjectionMatrixBuffer());
            pass.setUniform("Volume", parameters);
            pass.setUniform("Noise", noise, RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR));
            pass.setUniform("Roof", roof, linear);
            pass.setUniform("Currents", currents, linear);
            pass.setUniform("Previous", input == null ? noise : input, linear);
            pass.draw(3, 1, 0, 0);
        }
        previous = input;
        current = output;
    }

    private static void release(GpuTextureView view) {
        if (view == null) return;
        var texture = view.texture();
        view.close();
        texture.close();
    }

    @Override public void close() {
        release(current);
        release(previous);
        release(display);
        current = null;
        previous = null;
        display = null;
        prior = frame = null;
    }
}
