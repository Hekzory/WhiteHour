package dev.hekzory.whitehour.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.hekzory.whitehour.WhiteHour;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Offsets in blocks from the displayed model centre to the grip in the right hand. */
public record InstrumentGrip(float outward, float height, float depth) {
    // The carried lantern has a taller handle than the block placed in the world.
    private static final InstrumentGrip LANTERN = new InstrumentGrip(0.065f, 0.34f, 0.03f);
    private static final InstrumentGrip GAUGE = new InstrumentGrip(0.075f, -0.085f, -0.035f);
    private static final InstrumentGrip CLOCK = new InstrumentGrip(0.085f, -0.10f, -0.045f);

    public static InstrumentGrip forItem(ItemStack stack) {
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!WhiteHour.ID.equals(id.getNamespace())) return null;
        return switch (id.getPath()) {
            case "ward_lantern" -> LANTERN;
            case "gauge_post" -> GAUGE;
            case "mist_clock" -> CLOCK;
            default -> null;
        };
    }

    public static boolean clock(ItemStack stack) {
        return forItem(stack) == CLOCK;
    }

    public static boolean gauge(ItemStack stack) {
        return forItem(stack) == GAUGE;
    }

    public void sway(PoseStack pose, AABB bounds, HumanoidArm arm, float partialTick, float lift) {
        if (this != LANTERN) return;
        var pivot = anchor(bounds, arm);
        float tilt = FieldInstruments.swing(partialTick) * (1 - 0.8f * lift);
        pose.rotateAround(Axis.ZP.rotation(tilt), pivot.x, pivot.y, pivot.z);
    }

    private Vector3f anchor(AABB bounds, HumanoidArm arm) {
        int side = arm == HumanoidArm.RIGHT ? 1 : -1;
        var center = bounds.getCenter();
        return new Vector3f((float) center.x + side * outward, (float) center.y + height, (float) center.z + depth);
    }

    public void steadyLantern(PoseStack pose, AABB bounds, HumanoidArm arm, CameraRenderState camera) {
        if (this != LANTERN) return;
        // The handle follows the full swing. Limit the tilt so the body hangs below the fist.
        var pivot = anchor(bounds, arm);
        var rotation = pose.last().pose().getUnnormalizedRotation(new Quaternionf());
        var upright = ShaderPacks.active() ? rotation.conjugate() : rotation.difference(camera.orientation);
        pose.rotateAround(new Quaternionf().slerp(upright, 0.82f), pivot.x, pivot.y, pivot.z);
    }

    public void apply(PoseStack pose, AABB bounds, HumanoidArm arm, PlayerModelType model, CameraRenderState camera) {
        int side = arm == HumanoidArm.RIGHT ? 1 : -1;
        // Follow the moving grip, but aim the forearm back towards the shoulder
        // in view space. Rotating it with the item exposes its cut end mid-swing.
        var grip = anchor(bounds, arm);
        pose.last().pose().transformPosition(grip);
        // With a pack enabled Iris submits hands in view space already.
        // Applying the camera a second time flips the sleeve when looking south.
        boolean viewSpace = ShaderPacks.active();
        if (!viewSpace) camera.viewRotationMatrix.transformPosition(grip);
        var direction = new Vector3f(side * 1.04f, -0.75f, -0.21f).sub(grip).normalize();
        pose.last().setIdentity();
        if (!viewSpace) pose.rotate(camera.orientation);
        pose.translate(grip.x, grip.y, grip.z);
        pose.rotate(Axis.YP, (float) Math.atan2(direction.x, direction.z));
        pose.rotate(Axis.XP, (float) -Math.acos(Math.clamp(-direction.y, -1, 1)));
        pose.rotateDegrees(Axis.YP, 180);

        // Intersect the arm with the bottom of the hand projection. Allow 0.185 blocks
        // for the sleeve diagonal and 11 skin pixels from the palm to the shoulder end.
        float bottom = (float) Math.tan(Math.toRadians(camera.hudFov * 0.5));
        float reach = (grip.y - bottom * grip.z + 0.185f) / Math.max(0.2f, bottom * direction.z - direction.y);
        pose.scale(0.74f, Math.max(0.74f, reach * 16 / 11), 0.74f);

        // Move the vanilla arm's pivot from the shoulder to the palm. AvatarRenderer
        // rolls the arm by 0.1 radians. The slim palm centre shifts by half a skin pixel.
        float offset = model == PlayerModelType.SLIM ? 0.5f : 1;
        pose.translate(side * offset / 16, -9f / 16, 0);
        pose.rotate(Axis.ZP, -side * 0.1f);
        pose.translate(side * 5f / 16, -2f / 16, 0);
    }
}
