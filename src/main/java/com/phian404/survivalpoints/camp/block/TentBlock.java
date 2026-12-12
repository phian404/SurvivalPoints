package com.phian404.survivalpoints.camp.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import com.phian404.survivalpoints.camp.blockentity.TentBlockEntity;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Большая палатка: модель 2×2,6 клетки ставится одним блоком-якорем, вход —
 * со стороны {@code FACING}, якорь у входного конца, а не в середине.
 */
public final class TentBlock extends Block implements EntityBlock {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    /**
     * Габарит модели палатки в пикселях: это и выделение, и основа коллизии.
     *
     * <p>Числа сняты с {@code models/block/tent_base.json}: полотно -8..24 по X,
     * -10..32 по Z, верх 21,6. Прежний след 3×3 вокруг якоря не совпадал ни с
     * моделью, ни с тем, где стоит вход.
     */
    private static final VoxelShape[] SHAPE = new VoxelShape[4];

    /**
     * Единый коллизионный объём палатки: footprint 3×3 блока,
     * высота 1,5 блока от уровня земли. Не зависит от направления палатки.
     *
     * <p>Спящие NPC временно отключают физику и размещаются внутри палатки;
     * при пробуждении CampRestGoal переносит их на внешнюю клетку входа
     * до возврата физики. Поэтому объём не должен вызывать удушье у жителей.
     */
    private static final VoxelShape COLLISION_SHAPE =
            Block.box(-16.0D, 0.0D, -16.0D, 32.0D, 24.0D, 32.0D);

    static {
        // Постановка поворачивает модель вокруг центра клетки (8, 8): y=90 даёт
        // (x, z) -> (16-z, x), y=180 -> (16-x, 16-z), y=270 -> (z, 16-x).
        SHAPE[Direction.NORTH.get2DDataValue()] = Block.box(-8.0D, 0.0D, -11.0D, 24.0D, 22.0D, 32.0D);
        SHAPE[Direction.EAST.get2DDataValue()] = Block.box(-16.0D, 0.0D, -8.0D, 27.0D, 22.0D, 24.0D);
        SHAPE[Direction.SOUTH.get2DDataValue()] = Block.box(-8.0D, 0.0D, -16.0D, 24.0D, 22.0D, 27.0D);
        SHAPE[Direction.WEST.get2DDataValue()] = Block.box(-11.0D, 0.0D, -8.0D, 32.0D, 22.0D, 24.0D);
    }

    public TentBlock() {
        super(BlockBehaviour.Properties.of().strength(0.8F).sound(SoundType.WOOL).noOcclusion());
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TentBlockEntity(pos, state);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(FACING); }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }

    /**
     * Опора проверяется только под якорем: след палатки проверяет постановка
     * ({@code CampTents}), а при каждом обновлении соседей такая проверка
     * снимала палатку, если рядом ставили блок.
     */
    @Override
    public boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        BlockPos support = pos.below();
        return level.getBlockState(support).isFaceSturdy(level, support, Direction.UP);
    }

    @Override
    public BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                  LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return canSurvive(state, level, pos) ? state : Blocks.AIR.defaultBlockState();
    }

    /** Выделение — весь габарит модели: рамка читается как «эта палатка целиком». */
    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
                               net.minecraft.world.phys.shapes.CollisionContext context) {
        return SHAPE[state.getValue(FACING).get2DDataValue()];
    }

    /**
     * Коллизия — сплошное полотно модели.
     *
     * <p>Проёма нет намеренно. Полотно палатки — это ткань: сквозь неё не ходят.
     * Прежняя коллизия оставляла спереди щель 12 px «под вход», и в неё заходили
     * с угла, а внутри тела застревали между пологами: pathfinder считал якорь
     * проходимым, вёл жителя внутрь, и обратно он уже не находил створа.
     * Житель спит и просыпается у входа снаружи — см. {@code CampTents.entrance}.
     */
    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos,
                                        net.minecraft.world.phys.shapes.CollisionContext context) {
        return COLLISION_SHAPE;
    }

    /**
     * Якорь палатки закрыт для пути.
     *
     * <p>Коллизия выходит за клетку, но pathfinder смотрит только на состояние
     * блока: неполный куб он считает проходимым и ведёт маршрут сквозь ткань.
     * Поэтому якорь помечается непроходимым, а тело дальше останавливает сама
     * коллизия полотна.
     */
    @Override
    public boolean isPathfindable(BlockState state, BlockGetter level, BlockPos pos,
                                  PathComputationType type) {
        return false;
    }

    @Override
    public VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) { return Shapes.empty(); }

    @Override
    public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }

}
