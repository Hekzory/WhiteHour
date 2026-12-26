package dev.hekzory.whitehour.world;

import dev.hekzory.whitehour.InstrumentReading.Source;
import dev.hekzory.whitehour.WhiteHour;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

final class WardLantern extends BlockEntity {
    static final TagKey<Block> BASES = Shelter.tag("lantern_bases");
    static final TagKey<Block> MOUNTS = Shelter.tag("lantern_mounts");
    private WardCharge charge = new WardCharge(-1);

    WardLantern(BlockPos pos, BlockState state) {
        super(WardSystem.LANTERN_TYPE, pos, state);
    }

    boolean active() {
        return !isRemoved() && charge.ready(WhiteHour.clearTicks())
                && getBlockState().getValue(WardLanternBlock.STAGE) == WardCharge.ACTIVE;
    }

    void reset() {
        charge = new WardCharge(-1);
        setChanged();
    }

    private boolean hanging() {
        return getBlockState().getValue(WardLanternBlock.HANGING);
    }

    /** Called on a support change, load or preparation deadline. No block entity ticker is installed. */
    void refresh(ServerLevel level) {
        if (isRemoved()) return;
        BlockPos pos = getBlockPos();
        BlockState state = getBlockState();
        boolean supported = state.canSurvive(level, pos)
                && (hanging() ? level.getBlockState(pos.above()).is(MOUNTS) : level.getBlockState(pos.below()).is(BASES));
        long old = charge.deadline();
        int stage = charge.update(supported, WhiteHour.enabled(level), WhiteHour.clearTicks(),
                WhiteHour.config().preparationSeconds, WhiteHour.clearWeather());
        if (old != charge.deadline()) setChanged();
        if (stage != state.getValue(WardLanternBlock.STAGE)) {
            level.setBlock(pos, state.setValue(WardLanternBlock.STAGE, stage), Block.UPDATE_CLIENTS);
        }
        WardSystem.schedule(this, stage == WardCharge.CHARGING ? charge.deadline() : -1);
    }

    void inspect(ServerPlayer player) {
        refresh(player.level());
        if (active()) {
            WardSystem.showBlock(player, Source.LANTERN, getBlockPos(),
                    Component.translatable("whitehour.hud.ready", WhiteHour.config().lanternRadius),
                    Component.translatable("whitehour.hud.sight"), 0);
            WardSystem.showField(player, getBlockPos());
            return;
        }
        var lines = inspection();
        long until = WhiteHour.enabled(player.level()) && WhiteHour.clearWeather() && charge.deadline() >= 0
                ? player.level().getGameTime() + charge.deadline() - WhiteHour.clearTicks() : 0;
        WardSystem.showBlock(player, Source.LANTERN, getBlockPos(), lines.getFirst(),
                lines.size() > 1 ? lines.get(1) : Component.empty(), until);
    }

    List<Component> inspection() {
        if (level == null || !WhiteHour.enabled(level)) {
            return List.of(Component.translatable("whitehour.ward.outside"));
        }
        if (active()) {
            return List.of(Component.translatable("whitehour.ward.active"),
                    Component.translatable("whitehour.ward.range", WhiteHour.config().lanternRadius),
                    Component.translatable("whitehour.ward.sight"));
        }
        if (charge.deadline() >= 0) {
            long remaining = Math.max(0, charge.deadline() - WhiteHour.clearTicks() + 19) / 20;
            return List.of(Component.translatable(WhiteHour.clearWeather()
                            ? "whitehour.ward.preparing" : "whitehour.ward.paused"),
                    Component.translatable("whitehour.ward.remaining", remaining));
        }
        // Respect custom or empty support tags.
        return List.of(Component.translatable("whitehour.ward.inactive"), supportHint(level, hanging()));
    }

    static Component supportHint(Level level, boolean hanging) {
        var blocks = level.registryAccess().lookupOrThrow(Registries.BLOCK);
        for (var support : blocks.getTagOrEmpty(hanging ? MOUNTS : BASES)) {
            if (support.value().asItem() == Items.AIR) continue;
            return Component.translatable(hanging ? "whitehour.ward.mount" : "whitehour.ward.base",
                    support.value().getName());
        }
        return Component.translatable(hanging ? "whitehour.ward.noMount" : "whitehour.ward.noBase");
    }

    @Override
    protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        out.putLong("ready_at", charge.deadline());
        out.putLong("anchor", getBlockPos().asLong());
        out.putBoolean("hanging", hanging());
    }

    @Override
    protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        // Existing worlds only contain standing lanterns.
        charge = WardCharge.restore(in.getLongOr("ready_at", -1), in.getLongOr("anchor", Long.MIN_VALUE),
                getBlockPos().asLong(), in.getBooleanOr("hanging", false), hanging());
    }
}
