package dev.hekzory.whitehour.render;

import com.mojang.serialization.MapCodec;
import dev.hekzory.whitehour.GaugePulse;
import dev.hekzory.whitehour.InstrumentReadings;
import dev.hekzory.whitehour.MistPattern;
import dev.hekzory.whitehour.Phase;
import dev.hekzory.whitehour.WhiteHour;
import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.world.WardLanternItem;
import dev.hekzory.whitehour.world.WardSystem;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.numeric.RangeSelectItemModelProperty;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemStack;

/** Mutable motion is local to the current world, never stored on a stack. */
public final class FieldInstruments {
    private static final SoundEvent TICK = SoundEvent.createVariableRangeEvent(id("clock_tick"));
    private static final SoundEvent CLICK = SoundEvent.createVariableRangeEvent(id("clock_click"));
    private static FieldInstruments state = new FieldInstruments();
    private ClientLevel level;
    private final InstrumentReadings.Swing pendulum = new InstrumentReadings.Swing();
    private float yaw;
    private float gauge;
    private float lastGauge;
    private InteractionHand checked;
    private int pulseTicks;
    private boolean warded;
    private float flare;
    private long previousRemaining;
    private int ticking;
    private InteractionHand inspected;
    private int winding;

    private FieldInstruments() {}

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(WhiteHour.ID, path);
    }

    public static void init() {
        Registry.register(BuiltInClientRegistries.ITEM_MODEL_TYPE, id("instrument_part"), InstrumentPart.CODEC);
        Registry.register(BuiltInClientRegistries.RANGE_SELECT_ITEM_MODEL_PROPERTY_TYPE, id("clock_face"), ClockFace.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(GaugePulse.TYPE, (data, context) -> {
            state.checked = data.offhand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
            state.pulseTicks = 18;
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (level.isClientSide() && !player.isSpectator() && InstrumentGrip.clock(player.getItemInHand(hand))) {
                state.inspected = hand;
                state.winding = 12;
            }
            return InteractionResult.PASS;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> state = new FieldInstruments());
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.level != state.level) {
                state = new FieldInstruments();
                state.level = client.level;
                if (client.player != null) state.yaw = client.player.getYRot();
            }
            if (client.level != null && client.player != null && !client.isPaused()) state.tick(client);
        });
    }

    public static float inspection(InteractionHand hand, float partialTick) {
        if (state.inspected != hand || state.winding <= 0) return 0;
        return (float) Math.sin(Math.max(0, state.winding - partialTick) * Math.PI / 12);
    }

    static float swing(float partialTick) {
        return state.pendulum.at(partialTick);
    }

    static float reading(float partialTick) {
        return Mth.lerp(partialTick, state.lastGauge, state.gauge);
    }

    static float flare() {
        return state.flare;
    }

    static float confirmation(HumanoidArm arm, float partialTick) {
        var player = Minecraft.getInstance().player;
        if (state.pulseTicks <= 0 || player == null || state.checked.asArm(player.getMainArm()) != arm) return 0;
        return (float) Math.sin(Math.PI * Math.max(0, state.pulseTicks - partialTick) / 18);
    }

    static float dial() {
        var fog = ClientFog.current();
        if (fog == null || fog.phaseTicks() == 0) return -1;
        return InstrumentReadings.dial(fog.phase(), fog.phaseTicks(),
                fog.phaseEndsAt() - Minecraft.getInstance().level.getGameTime());
    }

    private void tick(Minecraft client) {
        var player = client.player;
        float turn = Mth.wrapDegrees(player.getYRot() - yaw);
        yaw = player.getYRot();
        boolean carries = player.isHolding(stack -> stack.getItem() instanceof WardLanternItem);
        var walk = player.walkAnimation;
        float stride = (float) Math.sin(walk.position(1) * 0.6662) * Math.min(1, walk.speed(1));
        pendulum.advance(carries ? 0.11f * stride - Math.clamp(turn * 0.008f, -0.15f, 0.15f) : 0);

        boolean measuring = WardSystem.surveying(player);
        if (pulseTicks > 0) pulseTicks = measuring ? pulseTicks - 1 : 0;
        boolean inside = (carries || measuring) && ClientFog.nearLight(player.getBoundingBox().getCenter());
        flare = carries && inside != warded ? 1 : flare * 0.8f;
        warded = inside;
        var fog = ClientFog.current();
        float target = 0;
        if (measuring && !inside && !ClientFog.sheltered()) {
            target = fog != null && fog.phase() == Phase.WHITEOUT ? ClientFog.exposure()
                    : ClientFog.strength() * InstrumentReadings.density(player.getY(), ClientFog.ceiling(), ClientFog.denseBelow());
            if (ClientFog.pattern() == MistPattern.WINDY) target *= 0.95f + 0.05f * (float) Math.sin(player.tickCount * 0.24);
        }
        lastGauge = gauge;
        gauge += (target - gauge) * 0.25f;

        if (winding > 0) {
            if (InstrumentGrip.clock(player.getItemInHand(inspected))) winding--;
            else winding = 0;
        }
        long remaining = fog == null ? 0 : fog.phaseEndsAt() - level.getGameTime();
        boolean clock = player.isHolding(InstrumentGrip::clock);
        if (clock && fog != null && fog.phaseTicks() > 0 && player.isAlive() && !player.isSpectator()
                && ClientFog.sounds() && ClientFog.volume() > 0) {
            if (previousRemaining > 10 && remaining <= 10 && remaining > 0) {
                sound(client, CLICK, 1, 0.64f);
            } else if (++ticking % 20 == 0) {
                sound(client, TICK, ticking % 40 == 0 ? 1.08f : 0.94f, 0.20f);
            }
        } else ticking = 0;
        previousRemaining = remaining;
    }

    private static void sound(Minecraft client, SoundEvent sound, float pitch, float gain) {
        client.getSoundManager().play(SimpleSoundInstance.forLocalAmbience(sound, pitch, gain * ClientFog.volume()));
    }

    /** The old clock faces remain available as a fallback outside active worlds. */
    private record ClockFace() implements RangeSelectItemModelProperty {
        private static final MapCodec<ClockFace> CODEC = MapCodec.unit(new ClockFace());

        @Override public MapCodec<ClockFace> type() { return CODEC; }

        @Override public float get(ItemStack stack, ClientLevel level, ItemOwner owner, int seed) {
            var fog = ClientFog.current();
            if (fog == null) return 0;
            if (fog.phaseTicks() == 0) return 7;
            return switch (fog.phase()) {
                case CLEAR -> Math.clamp((int) (dial() * 16), 0, 3);
                case WARNING -> 4;
                case WHITEOUT -> 5;
                case RETREAT -> 6;
            };
        }
    }
}
