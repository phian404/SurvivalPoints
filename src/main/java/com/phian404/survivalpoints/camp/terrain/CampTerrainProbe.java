package com.phian404.survivalpoints.camp.terrain;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Queue;
import java.util.Set;

/**
 * Чтение рельефа: где в колонке настоящий грунт и можно ли принять воду за лужу.
 *
 * <p>Класс только смотрит в мир и ничего не меняет: планировщик
 * ({@link CampSitePlanner}) по этим ответам решает, годится ли площадка, а
 * правку блоков делает {@link CampTerrainEditor}. Такое разделение позволяет
 * менять правила оценки рельефа, не трогая генерацию, и наоборот.
 *
 * <p>Оба маркера — обычные {@code int}, а не исключения и не
 * {@code Optional}: значения сравниваются в горячих циклах поиска площадки и
 * оценки ориентации, где аллокации на каждую клетку нежелательны.
 */
public final class CampTerrainProbe {

    /** Маркер {@link #findGroundY}: в колонке встречена вода или лава. */
    public static final int FLUID_FOUND = Integer.MAX_VALUE;

    /** Маркер {@link #findGroundY}: грунта в колонке нет. */
    public static final int NO_GROUND = Integer.MIN_VALUE;

    /**
     * Максимальная глубина микролужи в блоках.
     *
     * <p>Глубина считается от нижнего водного блока до твёрдого грунта. Один
     * блок — обычная лужа после дождя: её можно снять расчисткой и засыпать
     * подсыпкой двора. Два и более — уже водоём, который проще обойти.
     */
    private static final int PUDDLE_MAX_DEPTH = 1;

    /**
     * Максимальное число водных блоков в одной связной микролуже.
     *
     * <p>Ограничение по объёму не даёт принять за лужу протяжённую речку или
     * край пруда. Четыре блока — несколько соседних клеток глубиной в один
     * слой; всё больше считается крупной водой.
     */
    private static final int PUDDLE_MAX_BLOCKS = 4;

    /**
     * Предел обхода связной воды за пределами площадки.
     *
     * <p>Лужа у края площадки может продолжаться наружу. Обход проверяет её
     * до этого лимита, чтобы не сканировать неограниченную территорию; если
     * лимит исчерпан, вода считается крупной и кандидат отклоняется.
     */
    private static final int PUDDLE_SCAN_LIMIT = PUDDLE_MAX_BLOCKS + 1;

    private CampTerrainProbe() {
    }

    /**
     * Определить грунт под водой, если это безопасная микролужа.
     *
     * <p>Лава отклоняется сразу. Для воды проверяется глубина в стартовой
     * колонке и связная область по шести направлениям с жёстким лимитом
     * {@link #PUDDLE_SCAN_LIMIT}. Если область укладывается в лимит и под ней
     * есть твёрдый грунт, возвращается его Y — именно он становится
     * поверхностью клетки, а вода будет снята подготовкой площадки.
     *
     * @return Y грунта под водой или {@link #FLUID_FOUND}, если вода крупная
     */
    public static int resolvePuddleGroundY(ServerLevel level, int x, int z,
                                    BlockPos requestPos, boolean isRequestColumn) {
        int skipY = isRequestColumn ? requestPos.getY() : Integer.MIN_VALUE;
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        int waterTop = -1;
        for (int y = top; y >= level.getMinBuildHeight(); y--) {
            if (y == skipY) {
                continue;
            }
            FluidState fluid = level.getBlockState(new BlockPos(x, y, z)).getFluidState();
            if (fluid.is(FluidTags.LAVA)) {
                return FLUID_FOUND;
            }
            if (!fluid.is(FluidTags.WATER)) {
                continue;
            }
            if (waterTop < 0) {
                waterTop = y;
            }
        }
        if (waterTop < 0) {
            return FLUID_FOUND;
        }

        int groundY = waterTop - 1;
        while (groundY >= level.getMinBuildHeight()) {
            if (groundY == skipY) {
                groundY--;
                continue;
            }
            BlockState state = level.getBlockState(new BlockPos(x, groundY, z));
            if (!state.getFluidState().is(FluidTags.WATER)) {
                break;
            }
            groundY--;
        }
        if (groundY < level.getMinBuildHeight()
                || waterTop - groundY > PUDDLE_MAX_DEPTH) {
            return FLUID_FOUND;
        }

        Queue<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> visited = new HashSet<>();
        BlockPos start = new BlockPos(x, waterTop, z);
        queue.add(start);
        visited.add(start);
        int waterBlocks = 1;
        while (!queue.isEmpty()) {
            BlockPos pos = queue.poll();
            for (BlockPos next : new BlockPos[]{pos.above(), pos.below(), pos.north(),
                    pos.south(), pos.west(), pos.east()}) {
                if (!visited.add(next)) {
                    continue;
                }
                FluidState fluid = level.getBlockState(next).getFluidState();
                if (fluid.is(FluidTags.LAVA)) {
                    return FLUID_FOUND;
                }
                if (!fluid.is(FluidTags.WATER)) {
                    continue;
                }
                if (++waterBlocks > PUDDLE_SCAN_LIMIT) {
                    return FLUID_FOUND;
                }
                queue.add(next);
            }
        }
        return groundY;
    }

    /**
     * Найти настоящий грунт колонки.
     *
     * <p>Скан идёт сверху вниз от {@link Heightmap.Types#WORLD_SURFACE}: этот
     * тип включает любые блоки на поверхности, поэтому высокие цветы и
     * растения попадают в обзор, а не теряются, как при
     * {@code MOTION_BLOCKING_NO_LEAVES}.
     *
     * <p>Порядок проверок важен: жидкость проверяется первой, потому что вода
     * и лава сами являются {@code canBeReplaced()} и иначе были бы пропущены
     * как обычный воздух над грунтом. Затем пропускаются брёвна, листва,
     * заменяемое и всё неблокирующее — цветы, трава, саженцы.
     *
     * @param level серверный уровень
     * @param x     координата
     * @param z     координата
     * @return Y грунта, либо {@link #FLUID_FOUND}, либо {@link #NO_GROUND}
     */
    public static int findGroundY(ServerLevel level, int x, int z) {
        return findGroundY(level, x, z, Integer.MIN_VALUE);
    }

    /**
     * Найти грунт колонки, пропустив блок на заданном ярусе.
     *
     * <p>Нужно для колонки якоря: блок {@code camp_radio} — полноценный
     * твёрдый блок и по всем признакам выглядит как поверхность, но грунтом
     * не является. Пропуск по ярусу (а не по типу блока) не тянет в
     * планировщик зависимость от реестра блоков и работает для любого
     * якорного блока.
     *
     * @param level серверный уровень
     * @param x     координата
     * @param z     координата
     * @param skipY ярус, который нужно пропустить ({@code Integer.MIN_VALUE} — не пропускать)
     * @return Y грунта, либо {@link #FLUID_FOUND}, либо {@link #NO_GROUND}
     */
    public static int findGroundY(ServerLevel level, int x, int z, int skipY) {
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        for (int y = top; y >= level.getMinBuildHeight(); y--) {
            if (y == skipY) {
                continue;
            }
            BlockState state = level.getBlockState(new BlockPos(x, y, z));
            if (!state.getFluidState().isEmpty()) {
                return FLUID_FOUND;
            }
            if (state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES)
                    || state.canBeReplaced() || !state.blocksMotion()) {
                continue;
            }
            return y;
        }
        return NO_GROUND;
    }
}
