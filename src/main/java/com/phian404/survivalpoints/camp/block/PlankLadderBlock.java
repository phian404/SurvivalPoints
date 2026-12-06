package com.phian404.survivalpoints.camp.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;

/**
 * Дощатая лестница, которой не нужна стена за спиной.
 * <p>
 * Ванильный {@link LadderBlock} требует твёрдый блок напротив {@code FACING}
 * и принимает только горизонтальные грани. Здесь обе проверки сняты: лестница
 * висит сама (как лиана), поэтому её можно поставить на верхнюю грань блока и
 * продолжать вниз, цепляя следующие за нижнюю грань предыдущей.
 */
public class PlankLadderBlock extends LadderBlock {

    public PlankLadderBlock() {
        super(BlockBehaviour.Properties.of()
                .strength(0.4F)
                .sound(SoundType.LADDER)
                .noOcclusion());
    }

    @Override
    public boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return true;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState placed = super.getStateForPlacement(context);
        if (placed != null) {
            return placed;
        }
        Direction clicked = context.getClickedFace();
        if (clicked != Direction.UP && clicked != Direction.DOWN) {
            return null;
        }
        BlockPos pos = context.getClickedPos();
        return this.defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection())
                .setValue(WATERLOGGED, context.getLevel().getFluidState(pos).getType() == Fluids.WATER);
    }
}
