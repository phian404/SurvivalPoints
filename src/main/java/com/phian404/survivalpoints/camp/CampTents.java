package com.phian404.survivalpoints.camp;

import com.phian404.survivalpoints.camp.block.TentBlock;
import com.phian404.survivalpoints.camp.blockentity.TentBlockEntity;
import com.phian404.survivalpoints.camp.layout.CampTentBlock;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.CampTuning;
import com.phian404.survivalpoints.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Палатки лагеря: угловой блок, закрепление за жителями и декор.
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

    /**
     * Ставит пять палаток угловым блоком: четыре по углам квадрата 7×7 и
     * пятую сразу за блоком.
     *
     * <p>Если ни один угол не подошёл (старый лагерь без формы двора, тесный
     * двор, занятые углы), работает прежняя расстановка по кольцу.
     */
    public static void place(ServerLevel level, CampRecord record, int floorY) {
        if (record.getCourtyard() != null && placeBlock(level, record, floorY)) {
            return;
        }
        placeRing(level, record, floorY);
    }

    /**
     * Ищет свободное место под блок 7×7 и ставит его ближе к углу двора.
     *
     * <p>Углы двора заняты забором, вышкой и модулями, поэтому место
     * перебирается по клеткам: подходит любая площадка, где все пять палаток
     * встают целиком и не задевают ворота.
     */
    private static boolean placeBlock(ServerLevel level, CampRecord record, int floorY) {
        BlockPos center = record.getCenter();
        int radius = record.getRadius();
        int span = CampTentBlock.BLOCK;
        List<BlockPos> best = null;
        double bestScore = Double.MAX_VALUE;
        for (int x0 = center.getX() - radius + 2; x0 <= center.getX() + radius - span - 1; x0++) {
            for (int z0 = center.getZ() - radius + 2;
                 z0 <= center.getZ() + radius - span - 1; z0++) {
                int inwardX = x0 + span / 2 < center.getX() ? 1 : -1;
                int inwardZ = z0 + span / 2 < center.getZ() ? 1 : -1;
                for (List<int[]> layout : CampTentBlock.layouts(x0, z0, inwardX, inwardZ)) {
                    List<BlockPos> spots = spots(record, layout, floorY);
                    if (spots == null || !fits(level, record, spots)) {
                        continue;
                    }
                    double score = cornerScore(center, radius, x0 + span / 2, z0 + span / 2);
                    if (score < bestScore) {
                        bestScore = score;
                        best = spots;
                    }
                }
            }
        }
        if (best == null) {
            return false;
        }
        for (int i = 0; i < best.size(); i++) {
            BlockPos pos = best.get(i);
            BlockState tent = tentFor(i)
                    .defaultBlockState()
                    .setValue(TentBlock.FACING, facingCenter(pos, center));
            level.setBlock(pos, tent, Block.UPDATE_ALL);
        }
        placeBarrel(level, record, best);
        return true;
    }

    /** Пять позиций с полом лагеря или {@code null}, если след выходит из двора. */
    @Nullable
    private static List<BlockPos> spots(CampRecord record, List<int[]> layout, int floorY) {
        List<BlockPos> spots = new ArrayList<>(layout.size());
        for (int[] cell : layout) {
            BlockPos pos = new BlockPos(cell[0], floorY, cell[1]);
            if (!insideCourtyard(record, pos)) {
                return null;
            }
            spots.add(pos);
        }
        return spots;
    }

    /** Все палатки встают целиком и не перекрывают проход к калитке. */
    private static boolean fits(ServerLevel level, CampRecord record, List<BlockPos> spots) {
        for (BlockPos pos : spots) {
            if (nearGate(record, pos, 4) || !canPlaceTent(level, pos)) {
                return false;
            }
        }
        return true;
    }

    /** Чем ближе блок к углу двора, тем меньше счёт. */
    private static double cornerScore(BlockPos center, int radius, int x, int z) {
        double best = Double.MAX_VALUE;
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sz = -1; sz <= 1; sz += 2) {
                double dx = x - (center.getX() + sx * radius);
                double dz = z - (center.getZ() + sz * radius);
                best = Math.min(best, dx * dx + dz * dz);
            }
        }
        return best;
    }

    /**
     * Бочка у одной из палаток: какую палатку выбрать, решает центр лагеря,
     * поэтому у каждого лагеря декор свой, но повторяемый.
     */
    private static void placeBarrel(ServerLevel level, CampRecord record, List<BlockPos> tents) {
        if (tents.isEmpty()) {
            return;
        }
        int index = Math.floorMod(record.getCenter().hashCode(), tents.size());
        BlockPos tent = tents.get(index);
        int[][] offsets = {{0, 2}, {2, 0}, {-2, 0}, {0, -2}};
        for (int[] offset : offsets) {
            BlockPos pos = tent.offset(offset[0], 0, offset[1]);
            if (!record.isInsideCourtyard(pos)) {
                continue;
            }
            BlockPos below = pos.below();
            if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)
                    || !level.getBlockState(pos).isAir()) {
                continue;
            }
            level.setBlock(pos, ModBlocks.BARREL.get().defaultBlockState(), Block.UPDATE_ALL);
            return;
        }
    }

    /** Прежняя расстановка по кольцу: запасной путь для старых лагерей. */
    private static void placeRing(ServerLevel level, CampRecord record, int floorY) {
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
