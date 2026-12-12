package com.phian404.survivalpoints.camp;

import com.phian404.survivalpoints.camp.block.TentBlock;
import com.phian404.survivalpoints.camp.blockentity.TentBlockEntity;
import com.phian404.survivalpoints.camp.layout.CampTentBlock;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.site.CampSitePlanner;
import com.phian404.survivalpoints.camp.CampTuning;
import com.phian404.survivalpoints.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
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

    /** Шанс второй бочки: первая стоит всегда, вторая — реже, итого 1–2. */
    public static final float SECOND_BARREL_CHANCE = 0.3F;

    private static final int TENT_SPACING = 4;

    private CampTents() {
    }

    /**
     * Ставит палаточный проулок на плацу, который выделил план лагеря.
     *
     * <p>Место не перебирается: плац уже вырезан в свободном углу двора, между
     * рядом модулей и костром, поэтому палатки заведомо не встают ни на
     * тропинку, ни на костёр, ни на стену. Если плаца нет (старый лагерь без
     * формы двора), работает прежняя расстановка по кольцу.
     */
    public static void place(ServerLevel level, CampSitePlanner.Plan plan, CampRecord record) {
        // Цвет палатки выбирается от центра лагеря: у одного лагеря набор
        // всегда одинаковый, а у соседнего — другой.
        RandomSource random = RandomSource.create(plan.getCenter().asLong() ^ 0x7E47L);
        if (record.getCourtyard() != null && placeAlley(level, plan, record, random)) {
            return;
        }
        placeRing(level, record, plan.getFloorY(), random);
    }

    /** Проулок: ствол дорожки, пять палаток вдоль него и бочка. */
    private static boolean placeAlley(ServerLevel level, CampSitePlanner.Plan plan,
                                      CampRecord record, RandomSource random) {
        int floorY = plan.getFloorY();
        int x0 = plan.getTentOriginX();
        int z0 = plan.getTentOriginZ();
        List<int[]> cells = CampTentBlock.tents(x0, z0);
        List<BlockPos> spots = new ArrayList<>(TENT_COUNT);
        for (int[] cell : cells) {
            BlockPos pos = plan.localToWorld(cell[0], cell[1], floorY);
            if (!insideCourtyard(record, pos) || !canPlaceTent(level, pos)) {
                return false;
            }
            spots.add(pos);
        }
        for (int i = 0; i < spots.size(); i++) {
            BlockPos pos = spots.get(i);
            // Палатки смотрят поперёк проулка — прямо на противоположный ряд,
            // а не по диагонали на общую точку ствола: иначе две крайние
            // палатки трёхрядного ряда разворачиваются к средней.
            Direction facing = alleyFacing(cells.get(i)[0], x0, plan.getLayoutRotation());
            BlockState tent = tentFor(random)
                    .defaultBlockState()
                    .setValue(TentBlock.FACING, facing);
            level.setBlock(pos, tent, Block.UPDATE_ALL);
        }
        layTrunk(level, plan, x0, z0);
        placeBarrels(level, plan, record, random);
        return true;
    }

    /**
     * Бочки-модули 1×1 вдоль проулка.
     *
     * <p>Одна бочка в лагере есть всегда — между двумя восточными палатками.
     * Вторая добавляется с шансом {@link #SECOND_BARREL_CHANCE} в северо-восточном
     * углу: от одной до двух бочек, по одной на клетку, не впритык друг к другу
     * и не на дорожке. Раньше бочка стояла у калитки и перекрывала проход.
     */
    private static void placeBarrels(ServerLevel level, CampSitePlanner.Plan plan,
                                     CampRecord record, RandomSource random) {
        List<int[]> cells = CampTentBlock.barrels(plan.getTentOriginX(), plan.getTentOriginZ());
        int wanted = 1 + (random.nextFloat() < SECOND_BARREL_CHANCE ? 1 : 0);
        List<BlockPos> placed = new ArrayList<>(wanted);
        for (int i = 0; i < cells.size() && placed.size() < wanted; i++) {
            BlockPos pos = plan.localToWorld(cells.get(i)[0], cells.get(i)[1], plan.getFloorY());
            if (!barrelSpot(level, record, pos, placed)) {
                continue;
            }
            level.setBlock(pos, ModBlocks.BARREL.get().defaultBlockState(), Block.UPDATE_ALL);
            placed.add(pos);
        }
    }

    /** Клетка годится под бочку: двор, воздух, твёрдая опора, не калитка, не впритык. */
    private static boolean barrelSpot(ServerLevel level, CampRecord record, BlockPos pos,
                                      List<BlockPos> placed) {
        if (!insideCourtyard(record, pos) || !level.getBlockState(pos).isAir()) {
            return false;
        }
        BlockPos below = pos.below();
        if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
            return false;
        }
        BlockPos gate = record.getGatePos();
        if (gate != null && gate.distSqr(pos) <= 4.0D) {
            return false;
        }
        for (BlockPos other : placed) {
            if (other.distSqr(pos) < 4.0D) {
                return false;
            }
        }
        return true;
    }

    /**
     * Пол под палатками: дёрн вместо дорожки и без травы от костной муки.
     *
     * <p>Вызывается после прокладки дорожек и зелени: двор о палатках не знает
     * и кладёт dirt_path по своей сетке прямо под 3×3-след палатки, а костная
     * мука растит там траву. Дёрн возвращаем, траву — снимаем.
     *
     * @param level серверный уровень
     * @param plan  план застройки
     */
    public static void trimTentFloors(ServerLevel level, CampSitePlanner.Plan plan) {
        int x0 = plan.getTentOriginX();
        int z0 = plan.getTentOriginZ();
        for (int[] cell : CampTentBlock.tents(x0, z0)) {
            BlockPos pos = plan.localToWorld(cell[0], cell[1], plan.getFloorY());
            BlockState state = level.getBlockState(pos);
            if (state.getBlock() instanceof TentBlock) {
                tentFloor(level, pos, state.getValue(TentBlock.FACING));
            }
        }
    }

    /**
     * Вернуть дёрн в следе палатки и снять выращенную траву.
     *
     * <p>Клетку входа не трогаем: через неё к палатке идёт ветка проулка.
     *
     * @param level  серверный уровень
     * @param tent   клетка палатки
     * @param facing сторона входа
     */
    private static void tentFloor(ServerLevel level, BlockPos tent, Direction facing) {
        BlockPos door = tent.relative(facing).below();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos ground = tent.offset(dx, -1, dz);
                BlockState state = level.getBlockState(ground);
                if (!ground.equals(door)
                        && (state.is(Blocks.DIRT_PATH) || state.is(Blocks.COARSE_DIRT))) {
                    level.setBlock(ground, Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
                }
                BlockState plant = level.getBlockState(ground.above());
                if (plant.is(BlockTags.REPLACEABLE_BY_TREES)
                        || plant.is(BlockTags.FLOWERS)
                        || plant.is(BlockTags.TALL_FLOWERS)
                        || plant.is(Blocks.SNOW)) {
                    level.setBlock(ground.above(), Blocks.AIR.defaultBlockState(),
                            Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    /** Полотно дорожки проулка: пол под клетками ствола и веток. */
    private static void layTrunk(ServerLevel level, CampSitePlanner.Plan plan, int x0, int z0) {
        int floorY = plan.getFloorY();
        for (int[] cell : CampTentBlock.paths(x0, z0)) {
            BlockPos pos = plan.localToWorld(cell[0], cell[1], floorY);
            if (!level.getBlockState(pos).isAir()) {
                continue;
            }
            BlockPos ground = pos.below();
            if (level.getBlockState(ground).isAir()) {
                continue;
            }
            level.setBlock(ground, Blocks.DIRT_PATH.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    /** Бочка у проулка не ставится: её клетка упиралась в калитку. */

    /** Прежняя расстановка по кольцу: запасной путь для старых лагерей. */
    private static void placeRing(ServerLevel level, CampRecord record, int floorY,
                                  RandomSource random) {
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
                    BlockState tent = tentFor(random)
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

    /**
     * Клетка под пологом палатки.
     *
     * <p>Палатка — один блок-якорь с полотном 3×3, поэтому дорожку нельзя
     * класть ни под ней, ни по соседним клеткам её следа.
     */
    public static boolean underTent(ServerLevel level, BlockPos pos) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (level.getBlockState(pos.offset(dx, 0, dz)).getBlock() instanceof TentBlock) {
                    return true;
                }
            }
        }
        return false;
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

    /**
     * Клетка перед входом в палатку — вторая от якоря по его {@code facing}.
     *
     * <p>Именно вторая, а не соседняя. Полотно модели уходит вперёд от якоря
     * почти на два блока ({@code tent_base.json}: z до 32 px), то есть соседняя
     * клетка занята тканью почти целиком: тело 0,6 блока в ней не помещается и
     * оказывается внутри полотна. Свободна только вторая клетка. Там житель
     * появляется и просыпается, а спит — в самой палатке, под пологом.
     *
     * @param level серверный уровень
     * @param tent  позиция блока-якоря палатки
     * @return клетка входа или {@code null}, если по позиции не палатка
     */
    @Nullable
    public static BlockPos entrance(BlockGetter level, BlockPos tent) {
        BlockState state = level.getBlockState(tent);
        if (!(state.getBlock() instanceof TentBlock)) {
            return null;
        }
        return tent.relative(state.getValue(TentBlock.FACING), 2);
    }

    /** Освобождает палатку, если закреплённый за ней житель так и не появился. */
    public static void release(ServerLevel level, BlockPos tent) {
        if (level.getBlockEntity(tent) instanceof TentBlockEntity entity) {
            entity.setResident(null);
        }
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

    /**
     * Цвет палатки: три варианта, выбор случайный, но от сида лагеря.
     *
     * <p>Раньше цвет шёл по номеру палатки: пять штук всегда давали чёрную,
     * зелёную, красную, чёрную, зелёную — одинаковый ряд в каждом лагере.
     */
    private static Block tentFor(RandomSource random) {
        return switch (random.nextInt(3)) {
            case 1 -> ModBlocks.TENT_GREEN.get();
            case 2 -> ModBlocks.TENT_RED.get();
            default -> ModBlocks.TENT_BLACK.get();
        };
    }

    /**
     * Куда смотрит палатка проулка: поперёк дорожки, на противоположный ряд.
     *
     * <p>Западный ряд ({@code x0+2}) стоит левее ствола и смотрит на восток,
     * восточный ({@code x0+6}) — на запад. Направление берётся в локальной
     * сетке проулка и поворачивается на {@code layoutRotation}, как и сами
     * клетки через {@code localToWorld}: при повороте планировки палатки
     * остаются лицо в лицо противоположному ряду, а не к средней палатке.
     *
     * @param cellX          локальная координата палатки по X
     * @param x0             северо-западная клетка блока проулка
     * @param layoutRotation поворот локальной сетки лагеря
     * @return мировое направление входа палатки
     */
    public static Direction alleyFacing(int cellX, int x0, Rotation layoutRotation) {
        Direction local = CampTentBlock.westRow(cellX, x0)
                ? Direction.EAST : Direction.WEST;
        return layoutRotation.rotate(local);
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
