package com.phian404.survivalpoints.camp;

import com.phian404.survivalpoints.camp.block.TentBlock;
import com.phian404.survivalpoints.camp.blockentity.TentBlockEntity;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.CampTuning;
import com.phian404.survivalpoints.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Палатки лагеря: расстановка вдоль забора и закрепление за жителями.
 *
 * <p>Палатка занимает footprint 3×3 клетки одним блоком-якорем, поэтому
 * свободное место проверяется площадкой 3×3: и опора под ней, и два блока
 * воздуха над ней.
 */
public final class CampTents {
    public static final int TENT_COUNT = 5;

    private static final int TENT_SPACING = 4;

    private CampTents() {
    }

    /** Ставит палатки по внутреннему краю двора; ставит столько, сколько влезло. */
    public static void place(ServerLevel level, CampRecord record, int floorY) {
        BlockPos center = record.getCenter();
        int radius = Math.max(3, record.getRadius() - 2);
        int placed = 0;
        // Внешнее кольцо могут занимать ангар, склад или калитка, поэтому
        // перебираем кольца внутрь, пока не наберём пять палаток.
        for (int ring = radius; ring >= 2 && placed < TENT_COUNT; ring--) {
            for (int side = 0; side < 4 && placed < TENT_COUNT; side++) {
                for (int offset = -ring + 1; offset <= ring - 1 && placed < TENT_COUNT;
                     offset += TENT_SPACING) {
                    BlockPos pos = switch (side) {
                        case 0 -> new BlockPos(center.getX() + offset, floorY, center.getZ() - ring);
                        case 1 -> new BlockPos(center.getX() + offset, floorY, center.getZ() + ring);
                        case 2 -> new BlockPos(center.getX() - ring, floorY, center.getZ() + offset);
                        default -> new BlockPos(center.getX() + ring, floorY, center.getZ() + offset);
                    };
                    if (!insideCourtyard(record, pos)
                            || nearModule(record, CampTuning.WATCHTOWER_SLOT, pos, 5)
                            || nearGate(record, pos, 4)) {
                        // Палатка не должна перекрывать проход к вышке и калитке.
                        continue;
                    }
                    if (!canPlaceTent(level, pos)) {
                        continue;
                    }
                    BlockState tent = tentFor(placed)
                            .defaultBlockState()
                            .setValue(TentBlock.FACING, facingCenter(pos, center));
                    level.setBlock(pos, tent, Block.UPDATE_ALL);
                    placed++;
                }
            }
        }
    }

    /** Палатка занимает 3×3, поэтому весь след должен стоять во дворе. */
    private static boolean insideCourtyard(CampRecord record, BlockPos pos) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (!record.isInsideCourtyard(pos.offset(dx, 0, dz))) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Закрепляет за жителем свободную палатку; если свободных нет — ничего. */
    public static void assign(ServerLevel level, CampRecord record, UUID resident) {
        for (TentBlockEntity tent : tents(level, record)) {
            if (tent.getResident() == null) {
                tent.setResident(resident);
                return;
            }
        }
    }

    /** Палатка жителя; {@code null}, если ему ещё ничего не досталось. */
    @Nullable
    public static BlockPos tentFor(ServerLevel level, CampRecord record, UUID resident) {
        for (TentBlockEntity tent : tents(level, record)) {
            if (resident.equals(tent.getResident())) {
                return tent.getBlockPos();
            }
        }
        return null;
    }

    /** Близко ли место к модулю (по горизонтали): там палатку не ставим. */
    private static boolean nearModule(CampRecord record, String slotId, BlockPos pos, int distance) {
        var slot = record.getModuleSlot(slotId);
        if (slot == null) {
            return false;
        }
        return within(slot.getOrigin(), pos, distance);
    }

    private static boolean nearGate(CampRecord record, BlockPos pos, int distance) {
        BlockPos gate = record.getGatePos();
        return gate != null && within(gate, pos, distance);
    }

    private static boolean within(BlockPos a, BlockPos b, int distance) {
        return Math.abs(a.getX() - b.getX()) <= distance && Math.abs(a.getZ() - b.getZ()) <= distance;
    }

    private static boolean canPlaceTent(ServerLevel level, BlockPos pos) {
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                BlockPos support = pos.offset(x, -1, z);
                if (!level.getBlockState(support).isFaceSturdy(level, support, Direction.UP)) {
                    return false;
                }
            }
        }
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                for (int y = 0; y <= 1; y++) {
                    if (!level.getBlockState(pos.offset(x, y, z)).isAir()) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static Block tentFor(int index) {
        return switch (index % 3) {
            case 1 -> ModBlocks.TENT_GREEN.get();
            case 2 -> ModBlocks.TENT_RED.get();
            default -> ModBlocks.TENT_BLACK.get();
        };
    }

    private static Direction facingCenter(BlockPos pos, BlockPos center) {
        int dx = center.getX() - pos.getX();
        int dz = center.getZ() - pos.getZ();
        if (Math.abs(dx) >= Math.abs(dz)) {
            return dx >= 0 ? Direction.EAST : Direction.WEST;
        }
        return dz >= 0 ? Direction.SOUTH : Direction.NORTH;
    }

    private static Iterable<TentBlockEntity> tents(ServerLevel level, CampRecord record) {
        BlockPos center = record.getCenter();
        int radius = record.getRadius();
        java.util.List<TentBlockEntity> found = new java.util.ArrayList<>();
        for (int x = center.getX() - radius; x <= center.getX() + radius; x++) {
            for (int z = center.getZ() - radius; z <= center.getZ() + radius; z++) {
                for (int y = center.getY() - 4; y <= center.getY() + 4; y++) {
                    if (level.getBlockEntity(new BlockPos(x, y, z)) instanceof TentBlockEntity tent) {
                        found.add(tent);
                    }
                }
            }
        }
        return found;
    }
}
