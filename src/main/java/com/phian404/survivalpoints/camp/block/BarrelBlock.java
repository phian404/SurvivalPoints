package com.phian404.survivalpoints.camp.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Стальная бочка: декоративный блок по модели Blockbench.
 *
 * <p>Габарит модели — 13×15 px в основании (2..15 по X, 1..16 по Z) и 20 px по
 * высоте, поэтому блок не является полным кубом: {@code noOcclusion} и
 * собственный {@link VoxelShape} ровно по этим числам. Раньше коробка была
 * 9×9×12 от центра, и рамка выделения не совпадала с бочкой.
 *
 * <p>Огонь лежит на дне бочки, дым валит из неё так же часто, как из костра.
 *
 * <p>Свет в Minecraft у блока один на клетку, направленного «только вверх» не
 * бывает, поэтому огонь светит не из клетки бочки (тогда свет шёл бы сквозь её
 * стенки), а из невидимого источника в клетке над горловиной.
 */
public final class BarrelBlock extends Block {
    private static final VoxelShape SHAPE = Block.box(2.0D, 0.0D, 1.0D, 15.0D, 20.0D, 16.0D);

    private static final double FIRE_Y = 0.5D / 16.0D;
    private static final double RIM_Y = 20.0D / 16.0D;
    private static final double RIM_INWARD = 0.06D;
    private static final double SPREAD = 0.2D;

    /** Яркость над горловиной: чуть слабее факела, чтобы огонь читался как огонь. */
    private static final int GLOW_LEVEL = 13;
    private static final int GLOW_DELAY_TICKS = 20;

    public BarrelBlock() {
        super(BlockBehaviour.Properties.of().strength(1.5F).sound(SoundType.WOOD).noOcclusion().randomTicks());
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (level instanceof ServerLevel server) {
            placeGlow(server, pos);
            // Повторно, уже после установки: при постановке из структуры клетку
            // сверху структура ещё может перезаписать своими блоками.
            server.scheduleTick(pos, this, GLOW_DELAY_TICKS);
        }
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        placeGlow(level, pos);
    }

    @Override
    public void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        placeGlow(level, pos);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide) {
            BlockPos above = pos.above();
            if (level.getBlockState(above).is(Blocks.LIGHT)) {
                level.removeBlock(above, false);
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    /** Держит источник света над горловиной, не трогая чужие блоки. */
    private static void placeGlow(ServerLevel level, BlockPos pos) {
        BlockPos above = pos.above();
        BlockState up = level.getBlockState(above);
        if (up.isAir()) {
            level.setBlock(above, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, GLOW_LEVEL), 3);
        } else if (up.is(Blocks.LIGHT) && up.getValue(LightBlock.LEVEL) != GLOW_LEVEL) {
            level.setBlock(above, up.setValue(LightBlock.LEVEL, GLOW_LEVEL), 3);
        }
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos,
                                        CollisionContext context) {
        return SHAPE;
    }

    /**
     * Бочка закрыта для пути.
     *
     * <p>Коллизия у неё — неполный куб, а ванильное правило считает такой блок
     * проходимым: маршрут вёл жителя сквозь бочку, тело упиралось в железо, и
     * он стоял перед ней до таймаута отдыха. Клетка помечается непроходимой,
     * и pathfinder обходит бочку, как забор.
     */
    @Override
    public boolean isPathfindable(BlockState state, BlockGetter level, BlockPos pos,
                                  PathComputationType type) {
        return false;
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        double x = pos.getX() + 0.5D;
        double z = pos.getZ() + 0.5D;
        double fire = pos.getY() + FIRE_Y;
        double rim = pos.getY() + RIM_Y;

        // Пламя небольшое и только на дне: сама бочка костром не становится.
        if (random.nextInt(6) == 0) {
            level.addParticle(ParticleTypes.FLAME,
                    x + (random.nextDouble() - 0.5D) * SPREAD,
                    fire + random.nextDouble() * 0.1D,
                    z + (random.nextDouble() - 0.5D) * SPREAD,
                    0.0D, 0.02D, 0.0D);
        }
        // Дым из горловины пачками, но заметно реже прежнего.
        if (random.nextFloat() < 0.3F) {
            int puffs = 1 + random.nextInt(2);
            for (int i = 0; i < puffs; i++) {
                level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                        x + (random.nextDouble() - 0.5D) * SPREAD,
                        rim - RIM_INWARD + random.nextDouble() * 0.4D,
                        z + (random.nextDouble() - 0.5D) * SPREAD,
                        0.0D, 0.06D + random.nextDouble() * 0.04D, 0.0D);
            }
        }
        if (random.nextInt(5) == 0) {
            level.addParticle(ParticleTypes.LARGE_SMOKE,
                    x + (random.nextDouble() - 0.5D) * SPREAD,
                    rim - RIM_INWARD,
                    z + (random.nextDouble() - 0.5D) * SPREAD,
                    0.0D, 0.05D, 0.0D);
        }
    }
}
