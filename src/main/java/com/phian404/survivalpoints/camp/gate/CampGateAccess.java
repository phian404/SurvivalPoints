package com.phian404.survivalpoints.camp.gate;

import com.phian404.survivalpoints.camp.block.CampGateBlock;
import com.phian404.survivalpoints.camp.block.CampGateLeafBlock;
import com.phian404.survivalpoints.camp.block.CampGateRailBlock;
import com.phian404.survivalpoints.camp.block.CampGateRailSignBlock;
import com.phian404.survivalpoints.camp.layout.CampGateLayout;
import com.phian404.survivalpoints.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;

/**
 * Доступ к воротам лагеря независимо от их типа.
 *
 * <p>Новые лагеря получают откатные ворота 3×3: балка-рельс с табличкой
 * ({@link CampGateRailSignBlock}) хранит состояние {@code OPEN}, а створка
 * собрана из девяти клеток {@link CampGateLeafBlock}. Старые лагеря остаются
 * с дверью {@link CampGateBlock} 1×2 — она продолжает работать как раньше.
 * Диспетчер калитки, гол жителя, страж и ночной замок спрашивают состояние
 * через этот класс и не зависят от того, какой блок стоит в проёме.
 */
public final class CampGateAccess {

    /** На каком ярусе над нижней клеткой проёма лежит балка-рельс. */
    public static final int RAIL_HEIGHT = CampGateLayout.RAIL_OFFSET_Y;

    private CampGateAccess() {
    }

    /** Старая дверь 1×2 в проёме (в том числе ванильная дверь в тестах). */
    public static boolean isOldGate(Level level, BlockPos gatePos) {
        return level.getBlockState(gatePos).getBlock() instanceof DoorBlock;
    }

    /** Откатные ворота: над проёмом стоит балка с табличкой-контроллером. */
    public static boolean isNewGate(Level level, BlockPos gatePos) {
        return level.getBlockState(gatePos.above(RAIL_HEIGHT)).getBlock()
                instanceof CampGateRailSignBlock;
    }

    /** Ворота любого типа в клетке {@code gatePos}. */
    public static boolean isGate(Level level, BlockPos gatePos) {
        return isOldGate(level, gatePos) || isNewGate(level, gatePos)
                || level.getBlockState(gatePos).getBlock() instanceof CampGateLeafBlock;
    }

    /** Блок относится к воротам (для ночного замка и защиты от ПКМ). */
    public static boolean isGateBlock(BlockState state) {
        Block block = state.getBlock();
        return block instanceof CampGateBlock
                || block instanceof CampGateLeafBlock
                || block instanceof CampGateRailBlock
                || block instanceof CampGateRailSignBlock;
    }

    /** Открыты ли ворота. */
    public static boolean isOpen(Level level, BlockPos gatePos) {
        BlockState state = level.getBlockState(gatePos);
        if (state.getBlock() instanceof DoorBlock) {
            return state.getValue(DoorBlock.OPEN);
        }
        BlockState sign = level.getBlockState(gatePos.above(RAIL_HEIGHT));
        if (sign.getBlock() instanceof CampGateRailSignBlock) {
            return sign.getValue(CampGateRailSignBlock.OPEN);
        }
        if (state.getBlock() instanceof CampGateLeafBlock) {
            return false;
        }
        return true;
    }

    /** Направление наружу: у двери — {@code FACING}, у откатных — с таблички. */
    public static Direction facing(Level level, BlockPos gatePos) {
        BlockState state = level.getBlockState(gatePos);
        if (state.getBlock() instanceof DoorBlock) {
            return state.getValue(DoorBlock.FACING);
        }
        BlockState sign = level.getBlockState(gatePos.above(RAIL_HEIGHT));
        if (sign.getBlock() instanceof CampGateRailSignBlock) {
            return sign.getValue(CampGateRailSignBlock.FACING);
        }
        if (state.getBlock() instanceof CampGateLeafBlock) {
            return state.getValue(CampGateLeafBlock.FACING);
        }
        return Direction.NORTH;
    }

    /**
     * Открыть или закрыть ворота.
     *
     * <p>Старая дверь переключается {@link DoorBlock#setOpen}. Откатная створка
     * переносится из проёма за панели стены (или обратно), состояние
     * записывается в табличку, звук металла играет на клетке ворот.
     *
     * @return {@code true}, если состояние изменилось
     */
    public static boolean setOpen(ServerLevel level, BlockPos gatePos, boolean open) {
        BlockState state = level.getBlockState(gatePos);
        if (state.getBlock() instanceof DoorBlock door) {
            if (state.getValue(DoorBlock.OPEN) == open) {
                return false;
            }
            door.setOpen(null, level, state, gatePos, open);
            return true;
        }
        BlockPos signPos = gatePos.above(RAIL_HEIGHT);
        BlockState sign = level.getBlockState(signPos);
        if (!(sign.getBlock() instanceof CampGateRailSignBlock)) {
            return false;
        }
        if (sign.getValue(CampGateRailSignBlock.OPEN) == open) {
            return false;
        }
        Direction facing = sign.getValue(CampGateRailSignBlock.FACING);
        removeLeaf(level, gatePos, facing, false, Block.UPDATE_ALL);
        removeLeaf(level, gatePos, facing, true, Block.UPDATE_ALL);
        placeLeaf(level, gatePos, facing, open, Block.UPDATE_ALL);
        level.setBlock(signPos, sign.setValue(CampGateRailSignBlock.OPEN, open), Block.UPDATE_ALL);
        level.playSound(null, gatePos,
                open ? SoundEvents.IRON_DOOR_OPEN : SoundEvents.IRON_DOOR_CLOSE,
                SoundSource.BLOCKS, 1.0F, level.getRandom().nextFloat() * 0.1F + 0.9F);
        return true;
    }

    /** Переключить ворота в текущее противоположное состояние. */
    public static boolean toggle(ServerLevel level, BlockPos gatePos) {
        if (!isGate(level, gatePos)) {
            return false;
        }
        return setOpen(level, gatePos, !isOpen(level, gatePos));
    }

    /** Поставить откатные ворота в закрытом состоянии (генератор лагеря). */
    public static void placeGate(ServerLevel level, BlockPos gatePos, Direction facing) {
        placeRail(level, gatePos, facing);
        placeLeaf(level, gatePos, facing, false, Block.UPDATE_CLIENTS);
    }

    /** Поставить балку-рельс с табличкой по центру над проёмом. */
    public static void placeRail(ServerLevel level, BlockPos gatePos, Direction facing) {
        int fx = facing.getStepX();
        int fz = facing.getStepZ();
        for (int i = 0; i < CampGateLayout.RAIL_CELLS; i++) {
            int[] off = CampGateLayout.railOffset(i, fx, fz);
            BlockPos pos = gatePos.offset(off[0], off[1], off[2]);
            BlockState state;
            if (i == CampGateLayout.SIGN_RAIL_INDEX) {
                state = ModBlocks.CAMP_GATE_RAIL_SIGN.get().defaultBlockState()
                        .setValue(CampGateRailSignBlock.FACING, facing)
                        .setValue(CampGateRailSignBlock.OPEN, false);
            } else {
                state = ModBlocks.CAMP_GATE_RAIL.get().defaultBlockState()
                        .setValue(CampGateRailBlock.FACING, facing);
            }
            level.setBlock(pos, state, Block.UPDATE_CLIENTS);
        }
    }

    /** Поставить девять клеток створки в закрытое или открытое положение. */
    public static void placeLeaf(ServerLevel level, BlockPos gatePos, Direction facing,
                                 boolean open) {
        placeLeaf(level, gatePos, facing, open, Block.UPDATE_CLIENTS);
    }

    private static void placeLeaf(ServerLevel level, BlockPos gatePos, Direction facing,
                                  boolean open, int flags) {
        int fx = facing.getStepX();
        int fz = facing.getStepZ();
        for (int row = 0; row < CampGateLayout.LEAF_HEIGHT; row++) {
            for (int column = 0; column < CampGateLayout.LEAF_WIDTH; column++) {
                int[] off = CampGateLayout.leafOffset(column, row, open, fx, fz);
                BlockPos pos = gatePos.offset(off[0], off[1], off[2]);
                BlockState state = ModBlocks.CAMP_GATE_LEAF.get().defaultBlockState()
                        .setValue(CampGateLeafBlock.FACING, facing)
                        .setValue(CampGateLeafBlock.PART, CampGateLeafBlock.Part.of(column, row));
                level.setBlock(pos, state, flags);
            }
        }
    }

    /** Убрать клетки створки из закрытого или открытого положения. */
    public static void removeLeaf(ServerLevel level, BlockPos gatePos, Direction facing,
                                  boolean open) {
        removeLeaf(level, gatePos, facing, open, Block.UPDATE_CLIENTS);
    }

    private static void removeLeaf(ServerLevel level, BlockPos gatePos, Direction facing,
                                   boolean open, int flags) {
        int fx = facing.getStepX();
        int fz = facing.getStepZ();
        for (int row = 0; row < CampGateLayout.LEAF_HEIGHT; row++) {
            for (int column = 0; column < CampGateLayout.LEAF_WIDTH; column++) {
                int[] off = CampGateLayout.leafOffset(column, row, open, fx, fz);
                BlockPos pos = gatePos.offset(off[0], off[1], off[2]);
                if (level.getBlockState(pos).getBlock() instanceof CampGateLeafBlock) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), flags);
                }
            }
        }
    }

    /**
     * Снять ворота при удалении лагеря: старую дверь или откатную створку
     * вместе с балкой-рельсом. Рама проёма (стойки и наконечники) остаётся.
     */
    public static void clearGate(ServerLevel level, @Nullable BlockPos gatePos) {
        if (gatePos == null) {
            return;
        }
        BlockState state = level.getBlockState(gatePos);
        if (state.getBlock() instanceof DoorBlock) {
            if (level.getBlockState(gatePos.above()).getBlock() instanceof DoorBlock) {
                level.setBlock(gatePos.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            level.setBlock(gatePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            return;
        }
        BlockPos signPos = gatePos.above(RAIL_HEIGHT);
        BlockState sign = level.getBlockState(signPos);
        Direction facing = null;
        if (sign.getBlock() instanceof CampGateRailSignBlock) {
            facing = sign.getValue(CampGateRailSignBlock.FACING);
        } else if (state.getBlock() instanceof CampGateLeafBlock) {
            facing = state.getValue(CampGateLeafBlock.FACING);
        }
        if (facing == null) {
            return;
        }
        removeLeaf(level, gatePos, facing, false);
        removeLeaf(level, gatePos, facing, true);
        int fx = facing.getStepX();
        int fz = facing.getStepZ();
        for (int i = 0; i < CampGateLayout.RAIL_CELLS; i++) {
            int[] off = CampGateLayout.railOffset(i, fx, fz);
            BlockPos pos = gatePos.offset(off[0], off[1], off[2]);
            BlockState rail = level.getBlockState(pos);
            if (rail.getBlock() instanceof CampGateRailBlock
                    || rail.getBlock() instanceof CampGateRailSignBlock) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    /**
     * Объём проёма для проверки «никто не стоит в створе».
     *
     * <p>У откатных ворот это три клетки в ширину и три в высоту на линии
     * стены; у старой двери — одна клетка на два блока.
     */
    public static AABB openingBox(Level level, BlockPos gatePos) {
        if (isNewGate(level, gatePos)
                || level.getBlockState(gatePos).getBlock() instanceof CampGateLeafBlock) {
            Direction facing = facing(level, gatePos);
            int fx = facing.getStepX();
            int fz = facing.getStepZ();
            int rx = CampGateLayout.rightX(fx, fz);
            int rz = CampGateLayout.rightZ(fx, fz);
            BlockPos left = gatePos.offset(-rx, 0, -rz);
            BlockPos right = gatePos.offset(rx, 0, rz);
            double minX = Math.min(left.getX(), right.getX());
            double maxX = Math.max(left.getX(), right.getX()) + 1.0D;
            double minZ = Math.min(left.getZ(), right.getZ());
            double maxZ = Math.max(left.getZ(), right.getZ()) + 1.0D;
            return new AABB(minX, gatePos.getY(), minZ,
                    maxX, gatePos.getY() + CampGateLayout.LEAF_HEIGHT, maxZ);
        }
        return new AABB(gatePos.getX(), gatePos.getY(), gatePos.getZ(),
                gatePos.getX() + 1.0D, gatePos.getY() + 2.0D, gatePos.getZ() + 1.0D);
    }

    /**
     * Найти центр ворот по клетке створки, по которой кликнул игрок.
     *
     * @return клетка {@code gatePos} или {@code null}, если створка не от ворот
     */
    @Nullable
    public static BlockPos findGateFromLeaf(Level level, BlockPos leafPos, BlockState leafState) {
        if (!(leafState.getBlock() instanceof CampGateLeafBlock)) {
            return null;
        }
        Direction facing = leafState.getValue(CampGateLeafBlock.FACING);
        CampGateLeafBlock.Part part = leafState.getValue(CampGateLeafBlock.PART);
        int fx = facing.getStepX();
        int fz = facing.getStepZ();
        int rx = CampGateLayout.rightX(fx, fz);
        int rz = CampGateLayout.rightZ(fx, fz);
        int ix = CampGateLayout.insideX(fx, fz);
        int iz = CampGateLayout.insideZ(fx, fz);
        int column = part.column();
        int row = part.row();
        BlockPos closedCenter = leafPos.offset(-(column - 1) * rx, -row, -(column - 1) * rz);
        if (level.getBlockState(closedCenter.above(RAIL_HEIGHT)).getBlock()
                instanceof CampGateRailSignBlock) {
            return closedCenter;
        }
        BlockPos openCenter = closedCenter.offset(
                -CampGateLayout.SLIDE_DISTANCE * rx - ix, 0,
                -CampGateLayout.SLIDE_DISTANCE * rz - iz);
        if (level.getBlockState(openCenter.above(RAIL_HEIGHT)).getBlock()
                instanceof CampGateRailSignBlock) {
            return openCenter;
        }
        return null;
    }

    /**
     * Найти табличку-контроллер на балке по клику на любую её клетку.
     */
    @Nullable
    public static BlockPos findSignFromRail(Level level, BlockPos railPos, BlockState railState) {
        if (!railState.hasProperty(CampGateRailBlock.FACING)) {
            return null;
        }
        Direction facing = railState.getValue(CampGateRailBlock.FACING);
        int fx = facing.getStepX();
        int fz = facing.getStepZ();
        int rx = CampGateLayout.rightX(fx, fz);
        int rz = CampGateLayout.rightZ(fx, fz);
        for (int step = -4; step <= 4; step++) {
            if (step == 0) {
                continue;
            }
            BlockPos candidate = railPos.offset(step * rx, 0, step * rz);
            if (level.getBlockState(candidate).getBlock() instanceof CampGateRailSignBlock) {
                return candidate;
            }
        }
        return null;
    }
}
