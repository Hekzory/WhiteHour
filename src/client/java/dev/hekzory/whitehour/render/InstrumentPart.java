package dev.hekzory.whitehour.render;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.world.WardLanternItem;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.dispatch.BlockModelRotation;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.ModelRenderProperties;
import net.minecraft.client.resources.model.ResolvableModel;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.resources.Identifier;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** The case supplies the extents and grip. Each moving part uses that case's display transform. */
record InstrumentPart(Identifier model, Motion motion) implements ItemModel.Unbaked {
    static final MapCodec<InstrumentPart> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Identifier.CODEC.fieldOf("model").forGetter(InstrumentPart::model),
            StringRepresentable.fromEnum(Motion::values).fieldOf("motion").forGetter(InstrumentPart::motion)
    ).apply(instance, InstrumentPart::new));

    enum Motion implements StringRepresentable {
        FACE, HAND, GAUGE, CONFIRMATION, FLAME, DEW;

        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    @Override public MapCodec<InstrumentPart> type() { return CODEC; }

    @Override public void resolveDependencies(ResolvableModel.Resolver resolver) {
        resolver.markDependency(model);
    }

    @Override public ItemModel bake(ItemModel.BakingContext context, Matrix4fc transform) {
        var baker = context.blockModelBaker();
        var part = baker.getModel(model);
        var slots = part.getTopTextureSlots();
        var properties = ModelRenderProperties.fromResolvedModel(baker, part, slots);
        var quads = ItemQuads.split(part.bakeTopGeometry(slots, baker, BlockModelRotation.IDENTITY).getAll());
        return (state, stack, resolver, display, level, owner, seed) -> {
            boolean icon = display == ItemDisplayContext.GUI;
            if (icon && motion != Motion.FACE && motion != Motion.HAND) return;
            if (!icon && level == null) return;
            float partial = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
            Matrix4f local = new Matrix4f(transform);
            int tint = -1;
            switch (motion) {
                case FACE, HAND -> {
                    float dial = FieldInstruments.dial();
                    if (dial < 0) return;
                    if (motion == Motion.HAND) {
                        local.translate(0.5f, 0.5f, 0).rotateZ((float) (-Math.TAU * dial));
                        if (icon) local.scale(1.6f, 1, 1);
                        local.translate(-0.5f, -0.5f, 0);
                    }
                }
                case GAUGE, CONFIRMATION -> {
                    // Only the holder has the local reading. Never display their reading on another player's gauge.
                    boolean held = display.firstPerson() || display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                            || display == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
                    if (!held || owner != Minecraft.getInstance().player) return;
                    local.translate(0, 5.7f * FieldInstruments.reading(partial) / 16, 0);
                    if (motion == Motion.CONFIRMATION) {
                        var arm = display.leftHand() ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
                        float glow = FieldInstruments.confirmation(arm, partial);
                        if (glow <= 0) return;
                        // Reveal a narrow luminous band on the moving ring.
                        float center = 3.15f / 16;
                        local.translate(0, center, 0).scale(1, glow, 1).translate(0, -center, 0);
                    }
                }
                case DEW -> {
                    if (!display.firstPerson() || ClientFog.exposure() < 0.65f) return;
                    float drop = (level.getGameTime() % 160 + partial) / 160;
                    local.translate(0, -0.045f * drop * drop, 0);
                }
                case FLAME -> {
                    float t = (level.getGameTime() % 1200 + partial) + seed % 1200;
                    float flicker = (float) (0.6 * Math.sin(t * 0.69) + 0.4 * Math.sin(t * 1.37));
                    float flare = owner == Minecraft.getInstance().player ? FieldInstruments.flare() : 0;
                    if (owner instanceof Player player && (display.firstPerson()
                            || display == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                            || display == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND)) {
                        var signal = WardLanternItem.signal(player);
                        var arm = display.leftHand() ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
                        if (signal != null && signal.hand().asArm(player.getMainArm()) == arm) {
                            flare = Math.max(flare, 1.4f * signal.pulse(level.getGameTime(), partial));
                        }
                    }
                    // A tall flame must stay below the lid, even if a ward flares at the same time.
                    float height = Math.min(1.27f, 1 + 0.10f * flicker + 0.18f * flare);
                    // Stretch all four panes about the wick. The brass frame stays still.
                    local.translate(0, 0.23f, 0).scale(1, height, 1).translate(0, -0.23f, 0);
                    int warmth = Math.clamp((int) (233 + flicker * 14 + 26 * flare), 0, 255);
                    tint = 0xffff0000 | warmth << 8 | warmth;
                }
            }
            state.appendModelIdentityElement(this);
            state.setAnimated();
            var layer = state.newLayer();
            properties.applyToLayer(layer, display);
            layer.setLocalTransform(local);
            layer.setQuads(quads);
            if (motion == Motion.FLAME) layer.tintLayers().add(tint);
        };
    }
}
