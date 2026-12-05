package com.phian404.survivalpoints.camp.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Деревянная бочка: декоративный блок по модели Blockbench.
 *
 * <p>Геометрия модели занимает 9×9 px в основании (3.5..12.5) и 12 px по высоте,
 * поэтому блок не является полным кубом: {@code noOcclusion} и собственный
 * {@link VoxelShape} вместо стандартного куба.
 */
public final class BarrelBlock extends Block {
    private static final VoxelShape SHAPE = Block.box(3.5D, 0.0D, 3.5D, 12.5D, 12.0D, 12.5D);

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
}
