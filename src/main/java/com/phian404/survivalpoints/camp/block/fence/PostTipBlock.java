package com.phian404.survivalpoints.camp.block.fence;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Наконечник опоры: короткий оголовок 10 px на столб ограды.
 *
 * <p>Столб опоры занимает два яруса, а третий забирает проволока, поэтому
 * наконечник ставится в свободную клетку над ней и читается как срезанная
 * верхушка столба. Верхняя грань — боковая текстура бревна, а не спил: у
 * наконечника он смотрелся бы кольцами на маленькой площадке.
 */
public class PostTipBlock extends Block {

    /**
     * Столбик 8×8 px той же ширины, что и опора, высотой 10 px.
     *
     * <p>Геометрия сдвинута на 6 px вниз от дна своей клетки: клетку над
     * верхушкой столба занимает проволока (её нити кончаются на 9-м пикселе),
     * и наконечник, поднятый в свою клетку целиком, висел бы над проволокой.
     * Так он садится прямо на неё и читается продолжением столба.
     */
    private static final VoxelShape SHAPE = Block.box(4.0D, -6.0D, 4.0D, 12.0D, 4.0D, 12.0D);

    public PostTipBlock() {
        super(BlockBehaviour.Properties.of()
                .strength(4.0F, 8.0F)
                .requiresCorrectToolForDrops()
                .sound(SoundType.WOOD)
                .noOcclusion());
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos,
                                        CollisionContext context) {
        return SHAPE;
    }
}
