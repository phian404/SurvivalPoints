package com.phian404.survivalpoints.camp.block.fence;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Опора модульной системы ограждений (спека v1.1.7-final, §5.1).
 *
 * <p>Два состояния одного блока:
 * <ul>
 *   <li>ось {@code Y} — вертикальная колонна 8×8 px по центру блока
 *       ({@code 4..12} по X и Z) на полную высоту;</li>
 *   <li>ось {@code X}/{@code Z} — горизонтальный брус 8×8 px в верхней
 *       половине клетки ({@code 8..16} по Y), лежащий вдоль этой оси.</li>
 * </ul>
 *
 * <p><b>Установка.</b> Вертикально — по умолчанию. Горизонтально брус встаёт
 * только в бок от опоры: если игрок ткнул в грань вертикальной колонны или
 * в торец бруса вдоль той же оси, ось берётся по этой грани, иначе ставится
 * колонна. Поэтому колонну рядом с колонной ставят на верхнюю грань
 * основания, а наращивание вверх идёт по верхней грани опоры.
 *
 * <p><b>Торцы.</b> У бруса два конца вдоль оси, каждый — свойство
 * {@link EndType}:
 * <ul>
 *   <li>{@code POST} — рядом вертикальная опора: выступ 4 px <i>наружу</i>
 *       в её клетку, сечением 8×8, как язык у секции;</li>
 *   <li>{@code SLAB_BOTTOM}/{@code SLAB_TOP}/{@code SLAB_DOUBLE} — рядом
 *       полублок: накладка 4 px <i>внутри</i> своей клетки во всю ширину
 *       (16 px) и по высоте вровень с самим полублоком, то есть полублок
 *       продолжается в клетку бруса и упирается в его торец;</li>
 *   <li>{@code NONE} — конца нет.</li>
 * </ul>
 * Если полублок стоит в окружении и к нему подходят брусы с разных сторон,
 * каждый брус получает свою накладку — полублок оказывается охвачен
 * опорой с нескольких сторон.
 *
 * <p><b>Коллизия и рамка совпадают с моделью.</b> У вертикальной колонны
 * коллизия шире визуала: крылья в стороны секций закрывают тот же зазор
 * {@code 4 px}, а при пустом верхе колонна поднимается до 1.5 блока, чтобы
 * угол забора нельзя было перепрыгнуть. У горизонтального бруса коллизия
 * ровно по модели (брус с торцами), высота не поднимается.
 *
 * <p>Waterlog — стандартный паттерн {@link SimpleWaterloggedBlock}.
 */
public class PostBlock extends Block implements SimpleWaterloggedBlock {

    /** Тип торца бруса: пусто, вертикальная опора или полублок нужной половины. */
    public enum EndType implements StringRepresentable {
        NONE("none"),
        POST("post"),
        SLAB_BOTTOM("slab_bottom"),
        SLAB_TOP("slab_top"),
        SLAB_DOUBLE("slab_double");

        private final String name;

        EndType(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return this.name;
        }
    }

    /** Бок бруса: рядом может стоять полублок, к которому идёт накладка. */
    public enum SideType implements StringRepresentable {
        NONE("none"),
        SLAB_BOTTOM("slab_bottom"),
        SLAB_TOP("slab_top"),
        SLAB_DOUBLE("slab_double");

        private final String name;

        SideType(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return this.name;
        }
    }

    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;

    /** Ось опоры: {@code Y} — колонна, {@code X}/{@code Z} — горизонтальный брус. */
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.AXIS;

    /** Торец в отрицательную сторону оси (запад для X, север для Z). */
    public static final EnumProperty<EndType> END_NEG = EnumProperty.create("end_neg", EndType.class);
    /** Торец в положительную сторону оси (восток для X, юг для Z). */
    public static final EnumProperty<EndType> END_POS = EnumProperty.create("end_pos", EndType.class);

    /** Бок в отрицательную сторону второй горизонтальной оси (север для X, запад для Z). */
    public static final EnumProperty<SideType> SIDE_NEG = EnumProperty.create("side_neg", SideType.class);
    /** Бок в положительную сторону второй горизонтальной оси (юг для X, восток для Z). */
    public static final EnumProperty<SideType> SIDE_POS = EnumProperty.create("side_pos", SideType.class);

    /** Колонна 8×8 px полной высоты. */
    private static final VoxelShape SHAPE = Block.box(4.0D, 0.0D, 4.0D, 12.0D, 16.0D, 12.0D);

    /** Брус вдоль Z: 8×8 px в верхней половине клетки. */
    private static final VoxelShape BEAM_Z = Block.box(4.0D, 8.0D, 0.0D, 12.0D, 16.0D, 16.0D);
    /** Брус вдоль X: тот же брус, повёрнутый на 90°. */
    private static final VoxelShape BEAM_X = Block.box(0.0D, 8.0D, 4.0D, 16.0D, 16.0D, 12.0D);

    /** Выступы к вертикальной опоре: 4 px наружу, сечение бруса. */
    /*
     * Торец бруса в клетке столба: 4 px в глубину и во всю ширину грани.
     * Ширина 16, а не 8: два бруса в углу столба должны заполнить внешний
     * квадрат 4×4, иначе в углу остаётся сквозная дыра на уровне бруса.
     */
    private static final VoxelShape TONGUE_NORTH =
            Block.box(0.0D, 8.0D, -4.0D, 16.0D, 16.0D, 0.0D);
    private static final VoxelShape TONGUE_SOUTH =
            Block.box(0.0D, 8.0D, 16.0D, 16.0D, 16.0D, 20.0D);
    private static final VoxelShape TONGUE_WEST =
            Block.box(-4.0D, 8.0D, 0.0D, 0.0D, 16.0D, 16.0D);
    private static final VoxelShape TONGUE_EAST =
            Block.box(16.0D, 8.0D, 0.0D, 20.0D, 16.0D, 16.0D);

    /*
     * Продолжение полублока в клетку бруса: 4 px до торца бруса, во всю
     * ширину грани, по высоте — вровень с самим полублоком. Накладка
     * продолжает силуэт полублока, поэтому повторяет его половину.
     */
    private static final VoxelShape PLATE_LOW_NORTH =
            Block.box(0.0D, 0.0D, 0.0D, 16.0D, 8.0D, 4.0D);
    private static final VoxelShape PLATE_LOW_SOUTH =
            Block.box(0.0D, 0.0D, 12.0D, 16.0D, 8.0D, 16.0D);
    private static final VoxelShape PLATE_LOW_WEST =
            Block.box(0.0D, 0.0D, 0.0D, 4.0D, 8.0D, 16.0D);
    private static final VoxelShape PLATE_LOW_EAST =
            Block.box(12.0D, 0.0D, 0.0D, 16.0D, 8.0D, 16.0D);

    private static final VoxelShape PLATE_HIGH_NORTH =
            Block.box(0.0D, 8.0D, 0.0D, 16.0D, 16.0D, 4.0D);
    private static final VoxelShape PLATE_HIGH_SOUTH =
            Block.box(0.0D, 8.0D, 12.0D, 16.0D, 16.0D, 16.0D);
    private static final VoxelShape PLATE_HIGH_WEST =
            Block.box(0.0D, 8.0D, 0.0D, 4.0D, 16.0D, 16.0D);
    private static final VoxelShape PLATE_HIGH_EAST =
            Block.box(12.0D, 8.0D, 0.0D, 16.0D, 16.0D, 16.0D);

    private static final VoxelShape PLATE_FULL_NORTH =
            Block.box(0.0D, 0.0D, 0.0D, 16.0D, 16.0D, 4.0D);
    private static final VoxelShape PLATE_FULL_SOUTH =
            Block.box(0.0D, 0.0D, 12.0D, 16.0D, 16.0D, 16.0D);
    private static final VoxelShape PLATE_FULL_WEST =
            Block.box(0.0D, 0.0D, 0.0D, 4.0D, 16.0D, 16.0D);
    private static final VoxelShape PLATE_FULL_EAST =
            Block.box(12.0D, 0.0D, 0.0D, 16.0D, 16.0D, 16.0D);

    /** Накладки по индексу {@link Direction#get2DDataValue()}: юг, запад, север, восток. */
    private static final VoxelShape[] PLATE_LOW =
            {PLATE_LOW_SOUTH, PLATE_LOW_WEST, PLATE_LOW_NORTH, PLATE_LOW_EAST};
    private static final VoxelShape[] PLATE_HIGH =
            {PLATE_HIGH_SOUTH, PLATE_HIGH_WEST, PLATE_HIGH_NORTH, PLATE_HIGH_EAST};
    private static final VoxelShape[] PLATE_FULL =
            {PLATE_FULL_SOUTH, PLATE_FULL_WEST, PLATE_FULL_NORTH, PLATE_FULL_EAST};

    /*
     * Крылья коллизии вертикальной колонны: полоса от границы блока до
     * колонны, толщиной 6 px — вровень с полотном секции, чтобы на стыке
     * не оставалось ни щели, ни ступеньки.
     */
    private static final VoxelShape WING_NORTH =
            Block.box(5.0D, 0.0D, 0.0D, 11.0D, 16.0D, 4.0D);
    private static final VoxelShape WING_SOUTH =
            Block.box(5.0D, 0.0D, 12.0D, 11.0D, 16.0D, 16.0D);
    private static final VoxelShape WING_WEST =
            Block.box(0.0D, 0.0D, 5.0D, 4.0D, 16.0D, 11.0D);
    private static final VoxelShape WING_EAST =
            Block.box(12.0D, 0.0D, 5.0D, 16.0D, 16.0D, 11.0D);

    /** Колонна 1.5 блока, пока сверху воздух. */
    private static final VoxelShape TALL = Block.box(4.0D, 0.0D, 4.0D, 12.0D, 24.0D, 12.0D);
    private static final VoxelShape TALL_NORTH =
            Block.box(5.0D, 0.0D, 0.0D, 11.0D, 24.0D, 4.0D);
    private static final VoxelShape TALL_SOUTH =
            Block.box(5.0D, 0.0D, 12.0D, 11.0D, 24.0D, 16.0D);
    private static final VoxelShape TALL_WEST =
            Block.box(0.0D, 0.0D, 5.0D, 4.0D, 24.0D, 11.0D);
    private static final VoxelShape TALL_EAST =
            Block.box(12.0D, 0.0D, 5.0D, 16.0D, 24.0D, 11.0D);

    public PostBlock() {
        super(BlockBehaviour.Properties.of()
                .strength(4.0F, 8.0F)
                .requiresCorrectToolForDrops()
                .sound(SoundType.WOOD)
                .noOcclusion()
                .dynamicShape());
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(AXIS, Direction.Axis.Y)
                .setValue(WATERLOGGED, false)
                .setValue(END_NEG, EndType.NONE)
                .setValue(END_POS, EndType.NONE)
                .setValue(SIDE_NEG, SideType.NONE)
                .setValue(SIDE_POS, SideType.NONE));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS, WATERLOGGED, END_NEG, END_POS, SIDE_NEG, SIDE_POS);
    }

    /**
     * Ось при установке: горизонтальный брус — только когда игрок ткнул в бок
     * вертикальной колонны или в торец бруса вдоль той же оси. Во всех прочих
     * случаях ставится вертикальная опора, поэтому колонну можно ставить
     * рядом с колонной (на верхнюю грань основания) и наращивать вверх.
     */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        FluidState fluid = level.getFluidState(pos);
        Direction face = context.getClickedFace();

        BlockState state = this.defaultBlockState()
                .setValue(AXIS, pickAxis(level, context, face))
                .setValue(WATERLOGGED, fluid.getType() == Fluids.WATER);
        return applyEnds(state, level, pos);
    }

    private static Direction.Axis pickAxis(LevelReader level, BlockPlaceContext context, Direction face) {
        if (!face.getAxis().isHorizontal()) {
            return Direction.Axis.Y;
        }
        BlockPos supportPos = context.getClickedPos().relative(face.getOpposite());
        BlockState support = level.getBlockState(supportPos);
        if (support.getBlock() instanceof PostBlock
                && (support.getValue(AXIS) == Direction.Axis.Y
                    || support.getValue(AXIS) == face.getAxis())) {
            return face.getAxis();
        }
        return Direction.Axis.Y;
    }

    /**
     * Выставить торцы по соседям на концах бруса. У вертикальной колонны
     * торцов нет: к ней примыкают секции по своим правилам.
     */
    private static BlockState applyEnds(BlockState state, LevelReader level, BlockPos pos) {
        Direction.Axis axis = state.getValue(AXIS);
        if (axis == Direction.Axis.Y) {
            return state.setValue(END_NEG, EndType.NONE).setValue(END_POS, EndType.NONE)
                    .setValue(SIDE_NEG, SideType.NONE).setValue(SIDE_POS, SideType.NONE);
        }
        Direction sideNeg = sideNegDir(axis);
        return state
                .setValue(END_NEG, endAt(level, pos,
                        Direction.fromAxisAndDirection(axis, Direction.AxisDirection.NEGATIVE)))
                .setValue(END_POS, endAt(level, pos,
                        Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE)))
                .setValue(SIDE_NEG, sideAt(level, pos, sideNeg))
                .setValue(SIDE_POS, sideAt(level, pos, sideNeg.getOpposite()));
    }

    /** Бок с отрицательной стороны второй горизонтальной оси бруса. */
    private static Direction sideNegDir(Direction.Axis axis) {
        return axis == Direction.Axis.X ? Direction.NORTH : Direction.WEST;
    }

    /** Что стоит в соседней клетке на конце бруса. */
    private static EndType endAt(LevelReader level, BlockPos pos, Direction dir) {
        BlockState neighbor = level.getBlockState(pos.relative(dir));
        if (neighbor.getBlock() instanceof PostBlock
                && neighbor.getValue(AXIS) == Direction.Axis.Y) {
            return EndType.POST;
        }
        if (neighbor.getBlock() instanceof SlabBlock) {
            return switch (neighbor.getValue(SlabBlock.TYPE)) {
                case BOTTOM -> EndType.SLAB_BOTTOM;
                case TOP -> EndType.SLAB_TOP;
                default -> EndType.SLAB_DOUBLE;
            };
        }
        return EndType.NONE;
    }

    /** Что стоит в соседней клетке сбоку от бруса. */
    private static SideType sideAt(LevelReader level, BlockPos pos, Direction dir) {
        BlockState neighbor = level.getBlockState(pos.relative(dir));
        if (neighbor.getBlock() instanceof SlabBlock) {
            return switch (neighbor.getValue(SlabBlock.TYPE)) {
                case BOTTOM -> SideType.SLAB_BOTTOM;
                case TOP -> SideType.SLAB_TOP;
                default -> SideType.SLAB_DOUBLE;
            };
        }
        return SideType.NONE;
    }

    /** Есть ли вдоль оси сосед, на котором брус держится. */
    private static boolean connectsAlong(LevelReader level, BlockPos pos, Direction.Axis axis) {
        for (Direction.AxisDirection side : Direction.AxisDirection.values()) {
            BlockState neighbor = level.getBlockState(
                    pos.relative(Direction.fromAxisAndDirection(axis, side)));
            if (neighbor.getBlock() instanceof PostBlock
                    || neighbor.getBlock() instanceof SectionBlock
                    || neighbor.getBlock() instanceof SlabBlock) {
                return true;
            }
        }
        return false;
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return remapEnds(state, rotation::rotate);
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return remapEnds(state, mirror::mirror);
    }

    private static BlockState remapEnds(BlockState state,
                                        java.util.function.UnaryOperator<Direction> map) {
        Direction.Axis axis = state.getValue(AXIS);
        if (axis == Direction.Axis.Y) {
            return state;
        }
        Direction endNeg = Direction.fromAxisAndDirection(axis, Direction.AxisDirection.NEGATIVE);
        Direction endPos = Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE);
        Direction sideNeg = sideNegDir(axis);

        Direction movedEndNeg = map.apply(endNeg);
        Direction movedSideNeg = map.apply(sideNeg);
        Direction.Axis movedAxis = movedEndNeg.getAxis();

        BlockState result = state.setValue(AXIS, movedAxis)
                .setValue(END_NEG, EndType.NONE)
                .setValue(END_POS, EndType.NONE)
                .setValue(SIDE_NEG, SideType.NONE)
                .setValue(SIDE_POS, SideType.NONE);
        result = placeEnd(result, movedEndNeg, state.getValue(END_NEG));
        result = placeEnd(result, map.apply(endPos), state.getValue(END_POS));
        result = placeSide(result, movedAxis, movedSideNeg, state.getValue(SIDE_NEG));
        result = placeSide(result, movedAxis, map.apply(sideNeg.getOpposite()), state.getValue(SIDE_POS));
        return result;
    }

    /** Кладёт торец в тот конец, куда после поворота пришла его сторона мира. */
    private static BlockState placeEnd(BlockState state, Direction moved, EndType end) {
        if (end == EndType.NONE) {
            return state;
        }
        boolean negative = moved.getAxisDirection() == Direction.AxisDirection.NEGATIVE;
        return state.setValue(negative ? END_NEG : END_POS, end);
    }

    /** Кладёт бок в ту сторону, куда после поворота пришла его сторона мира. */
    private static BlockState placeSide(BlockState state, Direction.Axis axis, Direction moved, SideType side) {
        if (side == SideType.NONE) {
            return state;
        }
        return state.setValue(moved == sideNegDir(axis) ? SIDE_NEG : SIDE_POS, side);
    }

    /**
     * Колонна ставится на твёрдую поверхность или на другую опору, установка
     * на секцию запрещена (D-04). Брус существует, пока вдоль его оси есть
     * хоть одна опора, секция или полублок, — как у секции.
     */
    @Override
    public boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        if (state.getValue(AXIS) != Direction.Axis.Y) {
            return connectsAlong(level, pos, state.getValue(AXIS));
        }
        BlockPos belowPos = pos.below();
        BlockState below = level.getBlockState(belowPos);
        if (below.getBlock() instanceof SectionBlock) {
            return false;
        }
        return below.getBlock() instanceof PostBlock
                || below.isFaceSturdy(level, belowPos, Direction.UP);
    }

    /**
     * Опора не переживает потерю основания; брус — потерю опор на обоих
     * торцах. Удаление с дропом, как у секции (D-06).
     */
    @Override
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block block,
                                BlockPos fromPos, boolean isMoving) {
        if (!level.isClientSide() && !state.canSurvive(level, pos)) {
            level.destroyBlock(pos, true);
        }
    }

    /**
     * Смена соседа пересчитывает торец: брус у колонны или полублока
     * получает выступ/накладку, а после их снятия теряет (и сам удаляется,
     * если опор на концах не осталось).
     */
    @Override
    public BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                  LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (state.getValue(WATERLOGGED)) {
            level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        }
        BlockState updated = state;
        Direction.Axis axis = state.getValue(AXIS);
        if (axis != Direction.Axis.Y && direction.getAxis().isHorizontal()) {
            if (direction.getAxis() == axis) {
                EndType end = endAt(level, pos, direction);
                updated = direction.getAxisDirection() == Direction.AxisDirection.NEGATIVE
                        ? state.setValue(END_NEG, end)
                        : state.setValue(END_POS, end);
            } else {
                SideType side = sideAt(level, pos, direction);
                updated = direction == sideNegDir(axis)
                        ? state.setValue(SIDE_NEG, side)
                        : state.setValue(SIDE_POS, side);
            }
        }
        return super.updateShape(updated, direction, neighborState, level, pos, neighborPos);
    }

    /** Рамка выделения: колонна или брус с торцами — ровно то, что в модели. */
    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
                               CollisionContext context) {
        return beamShape(state);
    }

    private static VoxelShape beamShape(BlockState state) {
        Direction.Axis axis = state.getValue(AXIS);
        if (axis == Direction.Axis.Y) {
            return SHAPE;
        }
        VoxelShape shape = axis == Direction.Axis.X ? BEAM_X : BEAM_Z;
        shape = Shapes.or(shape, endShape(axis, Direction.AxisDirection.NEGATIVE, state.getValue(END_NEG)));
        shape = Shapes.or(shape, endShape(axis, Direction.AxisDirection.POSITIVE, state.getValue(END_POS)));
        shape = Shapes.or(shape, sideShape(sideNegDir(axis), state.getValue(SIDE_NEG)));
        shape = Shapes.or(shape, sideShape(sideNegDir(axis).getOpposite(), state.getValue(SIDE_POS)));
        return shape;
    }

    /** Накладка к полублоку с указанной стороны клетки, по уровню полублока. */
    private static VoxelShape sideShape(Direction dir, SideType side) {
        if (side == SideType.NONE) {
            return Shapes.empty();
        }
        int index = dir.get2DDataValue();
        return switch (side) {
            case NONE -> Shapes.empty();
            case SLAB_BOTTOM -> PLATE_LOW[index];
            case SLAB_TOP -> PLATE_HIGH[index];
            case SLAB_DOUBLE -> PLATE_FULL[index];
        };
    }

    private static VoxelShape endShape(Direction.Axis axis, Direction.AxisDirection side, EndType end) {
        if (end == EndType.NONE) {
            return Shapes.empty();
        }
        Direction dir = Direction.fromAxisAndDirection(axis, side);
        boolean negative = side == Direction.AxisDirection.NEGATIVE;
        boolean alongX = axis == Direction.Axis.X;
        int index = dir.get2DDataValue();
        return switch (end) {
            case NONE -> Shapes.empty();
            case POST -> alongX
                    ? (negative ? TONGUE_WEST : TONGUE_EAST)
                    : (negative ? TONGUE_NORTH : TONGUE_SOUTH);
            case SLAB_BOTTOM -> PLATE_LOW[index];
            case SLAB_TOP -> PLATE_HIGH[index];
            case SLAB_DOUBLE -> PLATE_FULL[index];
        };
    }

    /**
     * Коллизия: у колонны — крылья в стороны секций и высота 1.5 блока, пока
     * сверху воздух; у бруса — ровно модель, без подъёма высоты.
     */
    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos,
                                        CollisionContext context) {
        if (state.getValue(AXIS) != Direction.Axis.Y) {
            return beamShape(state);
        }

        boolean north = isSectionAt(level, pos, Direction.NORTH);
        boolean south = isSectionAt(level, pos, Direction.SOUTH);
        boolean west = isSectionAt(level, pos, Direction.WEST);
        boolean east = isSectionAt(level, pos, Direction.EAST);

        boolean tall = level.getBlockState(pos.above()).isAir();
        VoxelShape shape = tall ? TALL : SHAPE;
        if (north) {
            shape = Shapes.or(shape, tall ? TALL_NORTH : WING_NORTH);
        }
        if (south) {
            shape = Shapes.or(shape, tall ? TALL_SOUTH : WING_SOUTH);
        }
        if (west) {
            shape = Shapes.or(shape, tall ? TALL_WEST : WING_WEST);
        }
        if (east) {
            shape = Shapes.or(shape, tall ? TALL_EAST : WING_EAST);
        }
        return shape;
    }

    /**
     * Стоит ли в указанном направлении секция ограждения: лист, сетка,
     * доски. Проволока крыло не получает — она проходима и не должна
     * становиться стеной.
     */
    private static boolean isSectionAt(BlockGetter level, BlockPos pos, Direction dir) {
        Block block = level.getBlockState(pos.relative(dir)).getBlock();
        return block instanceof SheetSectionBlock
                || block instanceof MeshSectionBlock
                || block instanceof PlankSectionBlock;
    }

    /**
     * Опора непроходима для поиска пути, как ванильный {@code FenceBlock}.
     * Без этого мобы считали клетку проходимой (коллизия не полный блок)
     * и упирались в столб вместо поиска обхода.
     */
    @Override
    public boolean isPathfindable(BlockState state, BlockGetter level, BlockPos pos,
                                  PathComputationType type) {
        return false;
    }

    @Override
    public FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED)
                ? Fluids.WATER.getSource(false)
                : super.getFluidState(state);
    }

    @Override
    public boolean canPlaceLiquid(BlockGetter level, BlockPos pos, BlockState state, Fluid fluid) {
        return !state.getValue(WATERLOGGED)
                && (fluid == Fluids.WATER || fluid == Fluids.FLOWING_WATER);
    }

    @Override
    public boolean placeLiquid(LevelAccessor level, BlockPos pos, BlockState state,
                               FluidState fluidState) {
        if (!state.getValue(WATERLOGGED) && fluidState.getType() == Fluids.WATER) {
            if (!level.isClientSide()) {
                level.setBlock(pos, state.setValue(WATERLOGGED, true), Block.UPDATE_ALL);
                level.scheduleTick(pos, fluidState.getType(), fluidState.getType().getTickDelay(level));
            }
            return true;
        }
        return false;
    }
}
