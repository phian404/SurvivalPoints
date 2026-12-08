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
 * <p>На углах двора наконечник занимает клетку проволоки и стоит вместо неё:
 * полотно проволоки в этой клетке срезается, а соседние секции замыкаются на
 * оголовок торцами. У стоек проёма столб поднят выше стены, и наконечник
 * встаёт на его верхний блок. Верхняя грань — боковая текстура бревна, а не
 * спил: у наконечника он смотрелся бы кольцами на маленькой площадке.
 */
public class PostTipBlock extends Block {

    /**
     * Столбик 8×8 px той же ширины, что и опора, высотой 10 px.
     *
     * <p>Высота 10 px — ровно высота полотна проволоки ({@code box(...10...)}),
     * поэтому в клетке проволоки наконечник стыкуется с соседними секциями
     * вровень, без ступеньки и без захода в блок под собой.
     */
    private static final VoxelShape SHAPE = Block.box(4.0D, 0.0D, 4.0D, 12.0D, 10.0D, 12.0D);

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
