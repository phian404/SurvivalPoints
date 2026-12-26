package com.phian404.survivalpoints.camp.block;

import com.phian404.survivalpoints.camp.gate.CampGateAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;

import java.util.Locale;

/**
 * Клетка откатной створки ворот лагеря 3×3.
 *
 * <p>Створка собрана из девяти таких блоков: три столбца и три яруса.
 * Свойство {@link #PART} задаёт место клетки в створке (модель — её кусок
 * 16×16 px), {@link #FACING} — направление наружу, по которому повёрнута
 * модель. Закрытая створка стоит в проёме между стойками, открытая — сдвинута
 * на три клетки вбок и на клетку внутрь двора, за сетчатые панели стены.
 *
 * <p>ПКМ по створке переключает ворота тем же путём, что и у жителя:
 * {@link CampGateAccess#toggle}. Ночью ручное открытие запирает
 * {@code CampAccessEvents}.
 */
public class CampGateLeafBlock extends Block {

    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);

    /** Место клетки в створке: столбец слева направо и ярус снизу вверх. */
    public enum Part implements StringRepresentable {
        BOTTOM_LEFT(0, 0),
        BOTTOM_CENTER(1, 0),
        BOTTOM_RIGHT(2, 0),
        MIDDLE_LEFT(0, 1),
        MIDDLE_CENTER(1, 1),
        MIDDLE_RIGHT(2, 1),
        TOP_LEFT(0, 2),
        TOP_CENTER(1, 2),
        TOP_RIGHT(2, 2);

        private final int column;
        private final int row;

        Part(int column, int row) {
            this.column = column;
            this.row = row;
        }

        public int column() {
            return this.column;
        }

        public int row() {
            return this.row;
        }

        public static Part of(int column, int row) {
            for (Part part : values()) {
                if (part.column == column && part.row == row) {
                    return part;
                }
            }
            throw new IllegalArgumentException("leaf part " + column + "," + row);
        }

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public CampGateLeafBlock() {
        super(BlockBehaviour.Properties.of()
                .strength(4.0F, 8.0F)
                .requiresCorrectToolForDrops()
                .sound(SoundType.METAL)
                .noOcclusion());
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.SOUTH)
                .setValue(PART, Part.BOTTOM_CENTER));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, PART);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(PART, Part.BOTTOM_CENTER);
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        BlockPos gatePos = CampGateAccess.findGateFromLeaf(level, pos, state);
        if (gatePos == null) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide && level instanceof ServerLevel server) {
            CampGateAccess.toggle(server, gatePos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
