package com.phian404.survivalpoints.camp.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Стальная бочка: декоративный блок по модели Blockbench.
 *
 * <p>Геометрия модели занимает 9×9 px в основании (3.5..12.5) и 12 px по высоте,
 * поэтому блок не является полным кубом: {@code noOcclusion} и собственный
 * {@link VoxelShape} вместо стандартного куба.
 *
 * <p>Внутри горит огонь: сверху идёт дым, как у костра.
 */
public final class BarrelBlock extends Block {
    private static final VoxelShape SHAPE = Block.box(3.5D, 0.0D, 3.5D, 12.5D, 12.0D, 12.5D);

    private static final double TOP_Y = 20.0D / 16.0D;
    private static final double RIM_INWARD = 0.06D;
    private static final double SPREAD = 0.2D;

    public BarrelBlock() {
        super(BlockBehaviour.Properties.of().strength(1.5F).sound(SoundType.WOOD).noOcclusion());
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

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        double x = pos.getX() + 0.5D;
        double z = pos.getZ() + 0.5D;
        double top = pos.getY() + TOP_Y;

        if (random.nextInt(3) == 0) {
            level.addParticle(ParticleTypes.FLAME,
                    x + (random.nextDouble() - 0.5D) * SPREAD,
                    top - RIM_INWARD,
                    z + (random.nextDouble() - 0.5D) * SPREAD,
                    0.0D, 0.01D, 0.0D);
        }
        if (random.nextFloat() < 0.11F) {
            level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    x, top + 0.05D, z, 0.0D, 0.07D, 0.0D);
        }
        if (random.nextInt(8) == 0) {
            level.addParticle(ParticleTypes.SMOKE,
                    x + (random.nextDouble() - 0.5D) * SPREAD,
                    top - RIM_INWARD,
                    z + (random.nextDouble() - 0.5D) * SPREAD,
                    0.0D, 0.03D, 0.0D);
        }
    }
}
