package com.phian404.survivalpoints.camp.site;

import com.phian404.survivalpoints.camp.CampTuning;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.List;

/**
 * Поиск центра площадки: сетка кандидатов и готовность чанков под ними.
 *
 * <p>Класс не выбирает победителя и ничего не строит: он выдаёт центры в
 * порядке приоритета и отвечает, загружена ли область вокруг точки. Решение
 * «годится ли этот центр» принимает {@link CampSitePlanner}.
 *
 * <p>Порядок перебора детерминирован — без случайных чисел и без зависимости
 * от порядка обхода чанков. Это делает повторный расчёт площадки на том же
 * месте предсказуемым: игрок получает тот же лагерь, а тест — тот же ответ.
 */
public final class CampSiteSearch {

    /**
     * Максимальное смещение центра кандидата от запроса (в блоках).
     *
     * <p>Ограничение по горизонтали: поиск не уходит в неизвестные далёкие
     * чанки и остаётся предсказуемым для игрока, поставившего радио.
     */
    public static final int SITE_SEARCH_RADIUS = 6;

    /** Шаг сетки кандидатов (в блоках). */
    public static final int SITE_SEARCH_STEP = 2;

    /**
     * Предел числа проверенных кандидатов.
     *
     * <p>Бюджет фиксирован и покрывает всю сетку радиуса 6 с шагом 2:
     * {@code (2 * 6 / 2 + 1)^2 = 49} точек. Внешнее кольцо также участвует
     * в выборе, а незагруженные точки не расходуют бюджет.
     */
    public static final int SITE_SEARCH_MAX_CANDIDATES = 49;

    private CampSiteSearch() {
    }

    /**
     * Детерминированная сетка центров вокруг запроса.
     *
     * <p>Первым всегда идёт сам {@code requestPos}: на ровной площадке он
     * выигрывает по нулевому смещению. Затем кандидаты сортируются по
     * расстоянию до запроса, а при равном — по координатам. Это убирает
     * зависимость от порядка обхода чанков и от случайных чисел.
     *
     * @param requestPos исходная точка
     * @return список центров в порядке приоритета
     */
    static List<BlockPos> candidateCenters(BlockPos requestPos) {
        List<BlockPos> centers = new ArrayList<>();
        for (int dx = -SITE_SEARCH_RADIUS; dx <= SITE_SEARCH_RADIUS; dx += SITE_SEARCH_STEP) {
            for (int dz = -SITE_SEARCH_RADIUS; dz <= SITE_SEARCH_RADIUS; dz += SITE_SEARCH_STEP) {
                centers.add(new BlockPos(requestPos.getX() + dx, requestPos.getY(),
                        requestPos.getZ() + dz));
            }
        }
        centers.sort((a, b) -> {
            int da = squareDistance(a, requestPos);
            int db = squareDistance(b, requestPos);
            if (da != db) {
                return Integer.compare(da, db);
            }
            if (a.getX() != b.getX()) {
                return Integer.compare(a.getX(), b.getX());
            }
            return Integer.compare(a.getZ(), b.getZ());
        });
        return centers;
    }

    /** Квадрат горизонтального расстояния между точками. */
    static int squareDistance(BlockPos a, BlockPos b) {
        int dx = a.getX() - b.getX();
        int dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }

    /**
     * Проверить готовность области вокруг точки запроса.
     *
     * <p>Охват равен {@code radius + CAMP_CLEAR_MARGIN + EDGE_PROBE_STEPS} от
     * точки запроса плюс {@link #SITE_SEARCH_RADIUS} на возможное смещение
     * центра. Для компактного лагеря это {@code 10 + 3 + 3 + 6 = 22} блока.
     * Арифметика не дублируется: {@link #isAreaReady} считает extent один раз.
     *
     * <p>Каждый чанк проверяется через {@code getChunkNow} и должен иметь статус
     * не ниже {@link ChunkStatus#FULL}. {@code hasChunk} здесь недостаточен:
     * чанк может существовать в кэше, но ещё не быть готовым к чтению и изменению
     * блоков. Метод не запрашивает чанк и не запускает генерацию.
     *
     * @param level      серверный уровень
     * @param requestPos исходная точка запроса
     * @param radius     радиус лагеря
     * @return {@code true}, если вся область поиска полностью готова
     */
    public static boolean isSearchAreaReady(ServerLevel level, BlockPos requestPos, int radius) {
        return isAreaReady(level, requestPos, radius + SITE_SEARCH_RADIUS, true);
    }

    /**
     * Биом на поверхности колонки.
     *
     * <p>Единый метод для проверки точки кандидата и фактического центра лагеря.
     * Не использует {@code Plan.getCenter().getY()}: этот Y наследуется от точки
     * запроса и может не совпадать с поверхностью выбранной площадки.
     *
     * @param level серверный уровень
     * @param pos   точка (Y не используется)
     * @return биом поверхностного блока колонки
     */
    public static Holder<Biome> surfaceBiome(ServerLevel level, BlockPos pos) {
        int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, pos.getX(), pos.getZ());
        return level.getBiome(new BlockPos(pos.getX(), y, pos.getZ()));
    }

    /**
     * Проверить, что все чтения создания лагеря покрыты готовыми чанками.
     *
     * <p>Площадка и зона подготовки занимают {@code radius + CAMP_CLEAR_MARGIN}.
     * Дальше {@link CampTerrainRules#probeOuterTerrainY} читает рельеф за полосой
     * перехода: база — {@code radius + margin + 1}, затем ещё
     * {@code EDGE_PROBE_STEPS - 1} шагов. Поэтому общий радиус равен
     * {@code radius + margin + EDGE_PROBE_STEPS}; для текущих значений это
     * {@code 10 + 3 + 3 = 16}.
     *
     * @param level  серверный уровень
     * @param center центр кандидата
     * @param radius радиус лагеря
     * @param strict если {@code true} — {@code getChunkNow} + статус FULL;
     *               иначе прежний {@code hasChunk} ручного пути
     * @return {@code true}, если все нужные чанки готовы
     */
    static boolean isAreaReady(ServerLevel level, BlockPos center, int radius,
                               boolean strict) {
        int extent = radius + CampTuning.CAMP_CLEAR_MARGIN + CampTuning.EDGE_PROBE_STEPS;
        int minX = (center.getX() - extent) >> 4;
        int maxX = (center.getX() + extent) >> 4;
        int minZ = (center.getZ() - extent) >> 4;
        int maxZ = (center.getZ() + extent) >> 4;
        for (int cx = minX; cx <= maxX; cx++) {
            for (int cz = minZ; cz <= maxZ; cz++) {
                if (strict) {
                    LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null || !chunk.getStatus().isOrAfter(ChunkStatus.FULL)) {
                        return false;
                    }
                } else if (!level.getChunkSource().hasChunk(cx, cz)) {
                    return false;
                }
            }
        }
        return true;
    }
}
