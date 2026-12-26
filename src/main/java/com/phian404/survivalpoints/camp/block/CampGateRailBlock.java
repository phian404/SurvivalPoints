package com.phian404.survivalpoints.camp.block;

import com.phian404.survivalpoints.camp.gate.CampGateAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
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
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Балка-рельс откатных ворот: стальной брус 12 px с колючкой поверх.
 *
 * <p>Стоит на ярусе {@code floorY + 3} над проёмом и продолжается за стойку
 * в сторону, куда уезжает створка. Коллизии нет — балка висит над проходом.
 * ПКМ по балке переключает ворота: табличка-контроллер ищется вдоль рельса.
 */
public class CampGateRailBlock extends Block {

    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    private static final VoxelShape SHAPE_X = Shapes.or(
            Block.box(0.0D, 0.0D, 4.0D, 16.0D, 12.0D, 8.0D),
            Block.box(0.0D, 12.0D, 5.0D, 16.0D, 16.0D, 7.0D));
    private static final VoxelShape SHAPE_Z = Shapes.or(
            Block.box(4.0D, 0.0D, 0.0D, 8.0D, 12.0D, 16.0D),
            Block.box(5.0D, 12.0D, 0.0D, 7.0D, 16.0D, 16.0D));

    public CampGateRailBlock() {
        super(BlockBehaviour.Properties.of()
                .strength(4.0F, 8.0F)
                .requiresCorrectToolForDrops()
                .sound(SoundType.METAL)
                .noOcclusion());
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.SOUTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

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

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
                               CollisionContext context) {
        return state.getValue(FACING).getAxis() == Direction.Axis.X ? SHAPE_X : SHAPE_Z;
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos,
                                        CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        BlockPos signPos = CampGateAccess.findSignFromRail(level, pos, state);
        if (signPos == null) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide && level instanceof ServerLevel server) {
            CampGateAccess.toggle(server, signPos.below(CampGateAccess.RAIL_HEIGHT));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
