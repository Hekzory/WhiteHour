package dev.hekzory.whitehour.world;

import dev.hekzory.whitehour.WhiteHour;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

final class WardLantern extends BlockEntity {
    private static final TagKey<Block> BASES = Shelter.tag("lantern_bases");
    private WardCharge charge = new WardCharge(-1);

    WardLantern(BlockPos pos, BlockState state) {
        super(WardSystem.LANTERN_TYPE, pos, state);
    }

    boolean active() {
        return !isRemoved() && getBlockState().getValue(WardLanternBlock.STAGE) == WardCharge.ACTIVE;
    }

    void reset() {
        charge = new WardCharge(-1);
        setChanged();
    }

    /** Called on a base change, load or preparation deadline. No block entity ticker is installed. */
    void refresh(ServerLevel level) {
        if (isRemoved()) return;
        BlockPos pos = getBlockPos();
        boolean supported = WhiteHour.enabled(level) && level.getBlockState(pos.below()).is(BASES);
        long old = charge.deadline();
        int stage = charge.update(supported, WhiteHour.clearTicks(),
                WhiteHour.config().preparationSeconds, WhiteHour.clearWeather());
        if (old != charge.deadline()) setChanged();
        BlockState state = getBlockState();
        if (stage != state.getValue(WardLanternBlock.STAGE)) {
            level.setBlock(pos, state.setValue(WardLanternBlock.STAGE, stage), Block.UPDATE_CLIENTS);
        }
        WardSystem.schedule(this, stage == WardCharge.CHARGING ? charge.deadline() : -1);
    }

    void inspect(ServerPlayer player) {
        refresh(player.level());
        WardSystem.showReading(player, inspection());
        if (active()) WardSystem.showField(player, getBlockPos());
    }

    List<Component> inspection() {
        if (active()) {
            return List.of(Component.translatable("whitehour.ward.active"),
                    Component.translatable("whitehour.ward.range", WhiteHour.config().lanternRadius),
                    Component.translatable("whitehour.ward.sight"));
        }
        if (charge.deadline() >= 0) {
            long remaining = (charge.deadline() - WhiteHour.clearTicks() + 19) / 20;
            return List.of(Component.translatable("whitehour.ward.preparing"),
                    Component.translatable("whitehour.ward.remaining", remaining));
        }
        return List.of(Component.translatable("whitehour.ward.inactive"),
                Component.translatable("whitehour.ward.base"));
    }

    @Override
    protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        out.putLong("ready_at", charge.deadline());
        out.putLong("anchor", getBlockPos().asLong());
    }

    @Override
    protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        long anchor = in.getLongOr("anchor", Long.MIN_VALUE);
        charge = new WardCharge(anchor == getBlockPos().asLong() ? in.getLongOr("ready_at", -1) : -1);
    }
}
