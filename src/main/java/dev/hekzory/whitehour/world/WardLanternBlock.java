package dev.hekzory.whitehour.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

final class WardLanternBlock extends BaseEntityBlock {
    static final IntegerProperty STAGE = IntegerProperty.create("stage", 0, 2);
    static final BooleanProperty HANGING = BlockStateProperties.HANGING;
    private static final VoxelShape SHAPE = Block.box(3, 0, 3, 13, 16, 13);

    WardLanternBlock(Properties properties) {
        super(properties.lightLevel(state -> switch (state.getValue(STAGE)) {
            case WardCharge.ACTIVE -> 15;
            case WardCharge.CHARGING -> 9;
            default -> 4;
        }));
        registerDefaultState(stateDefinition.any().setValue(STAGE, WardCharge.IDLE).setValue(HANGING, false));
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        // A little spark escapes the vent while the lantern prepares. Its light level stays server-controlled.
        if (state.getValue(STAGE) == WardCharge.CHARGING && random.nextBoolean()) {
            level.addParticle(ParticleTypes.SMALL_FLAME, pos.getX() + 0.5, pos.getY() + 0.84,
                    pos.getZ() + 0.5, 0, 0.015, 0);
        }
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(STAGE, HANGING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        // Prefer the clicked support, then try the other side as a vanilla lantern does.
        for (Direction side : context.getNearestLookingDirections()) {
            if (side.getAxis() != Direction.Axis.Y) continue;
            BlockState state = defaultBlockState().setValue(HANGING, side == Direction.UP);
            if (state.canSurvive(context.getLevel(), context.getClickedPos())) return state;
        }
        return null;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WardLantern(pos, state);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return state.getValue(HANGING) ? Block.canSupportCenter(level, pos.above(), Direction.DOWN)
                : Block.canSupportRigidBlock(level, pos.below());
    }

    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos,
                                     Direction side, BlockPos neighbor, BlockState adjacent, RandomSource random) {
        Direction support = state.getValue(HANGING) ? Direction.UP : Direction.DOWN;
        if (side == support && !canSurvive(state, level, pos)) return Blocks.AIR.defaultBlockState();
        return state;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        // An in-place change of mounting can keep the block entity. Recheck after the state changes.
        if (old.is(this) && old.getValue(HANGING) != state.getValue(HANGING)
                && level instanceof ServerLevel server && server.getBlockEntity(pos) instanceof WardLantern lantern) {
            lantern.reset();
            WardSystem.schedule(lantern, 0);
        }
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity owner, ItemStack stack) {
        if (level instanceof ServerLevel server && server.getBlockEntity(pos) instanceof WardLantern lantern) {
            lantern.reset();
            lantern.refresh(server);
        }
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block other,
                                   Orientation orientation, boolean piston) {
        if (level instanceof ServerLevel server && server.getBlockEntity(pos) instanceof WardLantern lantern) {
            lantern.refresh(server);
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                                BlockHitResult hit) {
        if (player instanceof ServerPlayer server && level.getBlockEntity(pos) instanceof WardLantern lantern) {
            lantern.inspect(server);
        }
        return InteractionResult.SUCCESS;
    }
}
