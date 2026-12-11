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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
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
     * Коллизия — само полотно палатки, а не залитый след.
     *
     * <p>Стены: задняя, две боковые и два полога по бокам входа. Между пологами
     * остаётся проём 8 px по центру — та самая клетка входа, в которой житель
     * появляется и через которую заходит внутрь. Сквозь полотно пройти нельзя,
     * внутрь и наружу — только через проём.
     */
    private static final VoxelShape[] COLLISION = new VoxelShape[4];

    static {
        // Постановка поворачивает модель вокруг центра клетки (8, 8): y=90 даёт
        // (x, z) -> (16-z, x), y=180 -> (16-x, 16-z), y=270 -> (z, 16-x).
        SHAPE[Direction.NORTH.get2DDataValue()] = Block.box(-8.0D, 0.0D, -11.0D, 24.0D, 22.0D, 32.0D);
        SHAPE[Direction.EAST.get2DDataValue()] = Block.box(-16.0D, 0.0D, -8.0D, 27.0D, 22.0D, 24.0D);
        SHAPE[Direction.SOUTH.get2DDataValue()] = Block.box(-8.0D, 0.0D, -16.0D, 24.0D, 22.0D, 27.0D);
        SHAPE[Direction.WEST.get2DDataValue()] = Block.box(-11.0D, 0.0D, -8.0D, 32.0D, 22.0D, 24.0D);

        // Стены — по полотну модели, проём — её вход плюс по 1 px зазора.
        //
        // Прежние числа были подогнаны на глаз: стены стояли на x -8..-6 и 22..24,
        // пологи — до 3 и с 15, то есть проём коллизии (3..15) был на 2 px шире
        // полотна (3..13). В этот лишний кусок холста и заходили «с угла», а моб
        // 0.6 шириной в 10 px входа не влезал и застревал в полотне.
        // Полотно входа — 3..13; коллизия даёт 2..14: 12 px по центру клетки.
        // Режется по 1 px полога с каждой стороны — это и есть зазор под тело.
        VoxelShape walls = Shapes.or(
                Block.box(-8.0D, 0.0D, 30.0D, 24.0D, 22.0D, 32.0D),
                Block.box(-8.0D, 0.0D, -10.0D, -5.0D, 22.0D, 32.0D),
                Block.box(21.0D, 0.0D, -10.0D, 24.0D, 22.0D, 32.0D),
                Block.box(-8.0D, 0.0D, -10.0D, 2.0D, 22.0D, -8.0D),
                Block.box(14.0D, 0.0D, -10.0D, 24.0D, 22.0D, -8.0D));
        COLLISION[Direction.NORTH.get2DDataValue()] = walls;
        COLLISION[Direction.EAST.get2DDataValue()] = turn(walls, 1);
        COLLISION[Direction.SOUTH.get2DDataValue()] = turn(walls, 2);
        COLLISION[Direction.WEST.get2DDataValue()] = turn(walls, 3);
    }

    /** Поворот готовой формы вокруг центра клетки на {@code quarters} по 90°. */
    private static VoxelShape turn(VoxelShape shape, int quarters) {
        VoxelShape result = Shapes.empty();
        for (net.minecraft.world.phys.AABB box : shape.toAabbs()) {
            double x1 = box.minX;
            double z1 = box.minZ;
            double x2 = box.maxX;
            double z2 = box.maxZ;
            for (int i = 0; i < quarters; i++) {
                double nx1 = 1.0D - z2;
                double nz1 = x1;
                double nx2 = 1.0D - z1;
                double nz2 = x2;
                x1 = nx1;
                z1 = nz1;
                x2 = nx2;
                z2 = nz2;
            }
            result = Shapes.or(result, Shapes.box(x1, box.minY, z1, x2, box.maxY, z2));
        }
        return result;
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

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos,
                                        net.minecraft.world.phys.shapes.CollisionContext context) {
        return COLLISION[state.getValue(FACING).get2DDataValue()];
    }

    @Override
    public VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) { return Shapes.empty(); }

    /**
     * Клетка палатки проходима для поиска пути: тело идёт по центру, где проём.
     *
     * <p>Без этого pathfinder видел в якоре сплошное полотно и не вёл жителя ни
     * внутрь, ни наружу: попадали в палатку только телепортом, а при пробуждении
     * так же телепортом оказывались перед ней. Коллизия стен при этом остаётся —
     * тело выталкивает к центру клетки, к проёму.
     */
    @Override
    public boolean isPathfindable(BlockState state, BlockGetter level, BlockPos pos,
                                  net.minecraft.world.level.pathfinder.PathComputationType type) {
        return type == net.minecraft.world.level.pathfinder.PathComputationType.LAND;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
}
