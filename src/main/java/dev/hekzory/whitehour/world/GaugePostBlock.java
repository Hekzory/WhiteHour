package dev.hekzory.whitehour.world;

import dev.hekzory.whitehour.InstrumentReadings;
import dev.hekzory.whitehour.WhiteHour;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

final class GaugePostBlock extends Block {
    private static final VoxelShape SHAPE = Block.box(5, 0, 5, 11, 16, 11);

    private static final IntegerProperty READING = IntegerProperty.create("reading", 0, 6);

    GaugePostBlock(Properties properties) {
        super(properties.randomTicks());
        registerDefaultState(stateDefinition.any().setValue(READING, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(READING);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        if (!level.isClientSide() && !old.is(this)) level.scheduleTick(pos, this, 1);
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        // Old posts have no scheduled tick in their chunk until first visited.
        level.scheduleTick(pos, this, 1);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        float strength = WhiteHour.enabled(level) ? WhiteHour.mistStrength() : 0;
        int reading = 0;
        if (strength > 0 && pos.getY() < WhiteHour.ceiling()) {
            if (!level.hasNearbyAlivePlayer(pos.getX(), pos.getY(), pos.getZ(), 40)) {
                level.scheduleTick(pos, this, 80);
                return;
            }
            if (!WardSystem.warded(level, Vec3.atCenterOf(pos)) && !WardSystem.sheltered(level, pos)) {
                float density = InstrumentReadings.density(pos.getY(), WhiteHour.ceiling(), WhiteHour.denseBelow());
                reading = Math.round(6 * strength * density);
            }
        }
        if (state.getValue(READING) != reading) level.setBlock(pos, state.setValue(READING, reading), Block.UPDATE_CLIENTS);
        level.scheduleTick(pos, this, (strength == 0 ? 80 : 24) + random.nextInt(16));
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (state.getValue(READING) >= 4 && random.nextInt(4) == 0) {
            // Condensation collects on the overhang and occasionally runs down the post.
            var side = Direction.Plane.HORIZONTAL.getRandomDirection(random);
            level.addParticle(ParticleTypes.DRIPPING_WATER, pos.getX() + 0.5 + side.getStepX() * 0.18,
                    pos.getY() + 0.83, pos.getZ() + 0.5 + side.getStepZ() * 0.18, 0, 0, 0);
        }
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return Block.canSupportRigidBlock(level, pos.below());
    }

    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos,
                                     Direction side, BlockPos neighbor, BlockState adjacent, RandomSource random) {
        if (side == Direction.DOWN && !canSurvive(state, level, pos)) return Blocks.AIR.defaultBlockState();
        return state;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                                BlockHitResult hit) {
        if (player instanceof ServerPlayer server) WardSystem.inspectPost(server, pos);
        return InteractionResult.SUCCESS;
    }
}
