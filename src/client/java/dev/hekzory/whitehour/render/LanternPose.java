package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.world.WardLanternItem;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** One gesture drives the hand, the hanging lantern and its light in the mist. */
public record LanternPose(HumanoidArm arm, float lift) {
    private static final RenderStateDataKey<LanternPose> SIGNAL = RenderStateDataKey.create();
    // Offset from the avatar shoulder to the centre of the tall handle in arm space.
    public static final float PALM = 0.60f;
    public static final float GRIP = 0.084f;

    public static void extract(AvatarRenderState state, Player player, float partialTick) {
        var signal = WardLanternItem.signal(player);
        if (signal == null || !(player.getItemInHand(signal.hand()).getItem() instanceof WardLanternItem)) return;
        float lift = signal.lift(player.level().getGameTime(), partialTick);
        if (lift > 0) state.setData(SIGNAL, new LanternPose(signal.hand().asArm(player.getMainArm()), lift));
    }

    public static LanternPose get(AvatarRenderState state) {
        return state.getData(SIGNAL);
    }

    public float pitch(boolean crouching) {
        // Crouching rotates the unraised vanilla arm forwards by 0.4 radians.
        return lift * (crouching ? 2.46f : 2.06f);
    }

    public float outward() {
        return lift * 0.36f * (arm == HumanoidArm.RIGHT ? 1 : -1);
    }

    /** Counter some of the arm swing and let the lantern lag behind the footfall. */
    public static float counterSwing(HumanoidArm arm, float walk, float speed) {
        float side = arm == HumanoidArm.RIGHT ? 1 : -1;
        double phase = walk * 0.6662;
        return side * speed * (float) (0.32 * Math.cos(phase) - 0.08 * Math.sin(phase));
    }

    /** World position of the flame, before the next frame's model matrices exist. */
    Vec3 flame(Player player, float partialTick) {
        boolean crouching = player.isCrouching();
        float side = arm == HumanoidArm.RIGHT ? 1 : -1;
        var gait = player.walkAnimation;
        double swing = side * 0.5 * gait.speed(partialTick) * Math.cos(gait.position(partialTick) * 0.6662);
        double rest = Math.PI / 10 + swing - (crouching ? 0.4 : 0);
        double angle = rest + pitch(crouching);
        // Keep the flame seven pixels below the grip while the arm lifts.
        double tilt = rest - Math.PI / 10 - counterSwing(arm, gait.position(partialTick), gait.speed(partialTick));
        double down = PALM * Math.cos(angle) - GRIP * Math.sin(angle) + 0.4375 * Math.cos(tilt);
        double forward = PALM * Math.sin(angle) + GRIP * Math.cos(angle) + 0.4375 * Math.sin(tilt);
        double shoulder = 1.376 - (crouching ? 0.333 : 0);
        Vec3 offset = new Vec3(-side * 0.375 - forward * Math.sin(outward()), shoulder - down,
                forward * Math.cos(outward())).scale(0.9375 * player.getScale());
        return player.getPosition(partialTick).add(offset.yRot((float) -Math.toRadians(player.getPreciseBodyRotation(partialTick))));
    }
}
