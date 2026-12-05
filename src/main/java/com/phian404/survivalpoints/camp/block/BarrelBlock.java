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
 * <p>Огонь лежит на дне бочки, дым валит из неё так же часто, как из костра.
 */
public final class BarrelBlock extends Block {
    private static final VoxelShape SHAPE = Block.box(3.5D, 0.0D, 3.5D, 12.5D, 12.0D, 12.5D);

    private static final double FIRE_Y = 0.5D / 16.0D;
    private static final double RIM_Y = 20.0D / 16.0D;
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
        // Дым гуще, чем у костра: клубы идут из горловины пачками, а не по одному.
        if (random.nextFloat() < 0.5F) {
            int puffs = 2 + random.nextInt(2);
            for (int i = 0; i < puffs; i++) {
                level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                        x + (random.nextDouble() - 0.5D) * SPREAD,
                        rim - RIM_INWARD + random.nextDouble() * 0.4D,
                        z + (random.nextDouble() - 0.5D) * SPREAD,
                        0.0D, 0.06D + random.nextDouble() * 0.04D, 0.0D);
            }
        }
        if (random.nextInt(3) == 0) {
            level.addParticle(ParticleTypes.LARGE_SMOKE,
                    x + (random.nextDouble() - 0.5D) * SPREAD,
                    rim - RIM_INWARD,
                    z + (random.nextDouble() - 0.5D) * SPREAD,
                    0.0D, 0.05D, 0.0D);
        }
    }
}
