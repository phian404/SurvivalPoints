package com.phian404.survivalpoints.camp.site;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.CampTuning;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSavedData;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;

import javax.annotation.Nullable;
import java.util.Map;

/**
 * Проверки участка перед созданием лагеря.
 *
 * <p>Здесь собрано всё, что отвечает на вопрос «можно ли строить в этом
 * месте»: целостность шаблонов модулей, пересечение с готовыми структурами
 * мира, чужие объекты в зоне подготовки и близость других лагерей. Решения
 * «где ставить лагерь» и сам план остаются в {@link CampSitePlanner}: этот
 * класс не выбирает площадку, а только отказывает или пропускает её.
 *
 * <p>Все проверки вызываются до записи {@link CampRecord} в
 * {@link CampSavedData}: причина отказа должна быть известна раньше, чем в
 * мире появится запись без блоков.
 */
public final class CampSiteChecks {

    private CampSiteChecks() {
    }

    /**
     * Проверить, что шаблоны модулей существуют.
     *
     * <p>Делается до записи лагеря: отсутствующий шаблон — обычная ситуация
     * (не собран датапак), и узнавать о ней после создания записи нельзя.
     *
     * @param level серверный уровень
     * @return {@code null}, если всё на месте, иначе причина отказа
     */
    @Nullable
    public static String checkModules(ServerLevel level) {
        String[] modules = {CampTuning.WATCHTOWER_MODULE,
                CampTuning.FARM_MODULE_LVL1, CampTuning.FARM_MODULE_LVL2};
        for (String moduleId : modules) {
            String missing = checkTemplate(level, moduleId);
            if (missing != null) {
                return missing;
            }
        }
        return null;
    }

    @Nullable
    private static String checkTemplate(ServerLevel level, String moduleId) {
        ResourceLocation id = ResourceLocation.parse(moduleId);
        if (level.getStructureManager().get(id).isEmpty()) {
            return "Шаблон модуля " + moduleId + " не найден";
        }
        return null;
    }

    /**
     * Пересечение площадки с уже сгенерированными структурами мира.
     *
     * <p>Источник — {@link LevelChunk#getAllStarts()} и
     * {@link LevelChunk#getAllReferences()} уже загруженных чанков. Старт
     * структуры хранится в её стартовом чанке, который может лежать за пределами
     * площадки, поэтому дополнительно проверяются ссылки из чанков площадки.
     * Карты содержат все ванильные и модифицированные {@link StructureStart};
     * поиск и генерация структур не вызываются, чанки принудительно не
     * загружаются.
     *
     * <p>Сравниваются не общие габариты старта, а границы отдельных
     * {@link StructurePiece}: у крупных структур общий bounding box может
     * накрывать пустые чанки, и площадку не следует отбрасывать из-за них.
     * Зона лагеря — периметр плюс {@link CampTuning#CAMP_CLEAR_MARGIN}, по
     * высоте — диапазон реально изменяемых блоков (грунт под полом и верх
     * расчистки деревьев), тот же, что в {@link #checkPreparationZone}.
     *
     * @param level  серверный уровень
     * @param center центр кандидата
     * @param radius радиус лагеря
     * @param floorY выбранный ярус пола
     * @return причина отказа или {@code null}
     */
    public static StructureCheck findStructureConflict(ServerLevel level, BlockPos center,
                                                int radius, int floorY) {
        int margin = CampTuning.CAMP_CLEAR_MARGIN;
        int minX = center.getX() - radius - margin;
        int maxX = center.getX() + radius + margin;
        int minZ = center.getZ() - radius - margin;
        int maxZ = center.getZ() + radius + margin;
        int minY = floorY - 1 - CampTuning.CAMP_MAX_HEIGHT_DELTA;
        int maxY = floorY + CampTuning.CAMP_CLEAR_HEADROOM;

        int minChunkX = minX >> 4;
        int maxChunkX = maxX >> 4;
        int minChunkZ = minZ >> 4;
        int maxChunkZ = maxZ >> 4;

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }

                for (Map.Entry<Structure, StructureStart> entry : chunk.getAllStarts().entrySet()) {
                    String conflict = checkStructureStart(level, entry.getKey(), entry.getValue(),
                            minX, maxX, minY, maxY, minZ, maxZ);
                    if (conflict != null) {
                        return StructureCheck.conflict(conflict);
                    }
                }

                for (Map.Entry<Structure, LongSet> entry : chunk.getAllReferences().entrySet()) {
                    Structure structure = entry.getKey();
                    for (long reference : entry.getValue()) {
                        int startX = ChunkPos.getX(reference);
                        int startZ = ChunkPos.getZ(reference);
                        LevelChunk startChunk = level.getChunkSource().getChunkNow(startX, startZ);
                        if (startChunk == null) {
                            ResourceLocation id = level.registryAccess()
                                    .registryOrThrow(Registries.STRUCTURE)
                                    .getKey(structure);
                            // Незагруженный стартовый чанк — временная недоступность,
                            // а не окончательный отказ площадки.
                            return StructureCheck.notReady("Структура "
                                    + (id != null ? id : "?")
                                    + " не проверена: стартовый чанк " + startX + "," + startZ
                                    + " не загружен");
                        }
                        String conflict = checkStructureStart(level, structure,
                                startChunk.getStartForStructure(structure),
                                minX, maxX, minY, maxY, minZ, maxZ);
                        if (conflict != null) {
                            return StructureCheck.conflict(conflict);
                        }
                    }
                }
            }
        }
        return StructureCheck.clear();
    }

    /**
     * Проверить отдельные части одного старта на пересечение с зоной лагеря.
     */
    @Nullable
    private static String checkStructureStart(ServerLevel level, Structure structure,
                                              @Nullable StructureStart start,
                                              int minX, int maxX, int minY, int maxY,
                                              int minZ, int maxZ) {
        if (start == null || !start.isValid()) {
            return null;
        }
        for (StructurePiece piece : start.getPieces()) {
            BoundingBox box = piece.getBoundingBox();
            if (box.maxX() < minX || box.minX() > maxX
                    || box.maxZ() < minZ || box.minZ() > maxZ
                    || box.maxY() < minY || box.minY() > maxY) {
                continue;
            }
            ResourceLocation id = level.registryAccess()
                    .registryOrThrow(Registries.STRUCTURE)
                    .getKey(structure);
            return "Структура " + (id != null ? id : "?") + " у "
                    + box.minX() + "," + box.minY() + "," + box.minZ();
        }
        return null;
    }

    /**
     * Проверить, что в зоне подготовки площадки нет чужих объектов.
     *
     * <p>Зона — периметр плюс {@link CampTuning#CAMP_CLEAR_MARGIN} блоков
     * наружу: там подсыпается край и подход к воротам, поэтому объекты в этой
     * полосе тоже попадут под изменения. По вертикали проверка идёт от
     * {@code minY - 1} (грунт под самой низкой клеткой) до
     * {@code floorY + CAMP_CLEAR_HEADROOM} (верх расчистки деревьев).
     *
     * <p>Достаточно любого {@code BlockEntity} — сундук, печь, спавнер:
     * выравнивание снесло бы их вместе с содержимым. Полноценная защита
     * построек игрока здесь не делается — это отдельная задача ручного
     * создания лагерей.
     *
     * <p>Колонка исходного запроса пропускается: при установке радио-вышки в
     * игре её собственный {@code CampRadioBlockEntity} уже стоит в мире и иначе
     * блокировал бы создание лагеря.
     *
     * @param level серверный уровень
     * @param plan  рассчитанный план
     * @return причина отказа или {@code null}
     */
    @Nullable
    public static String checkPreparationZone(ServerLevel level, CampSitePlanner.Plan plan) {
        return checkPreparationZone(level, plan, true);
    }

    /**
     * Проверить зону подготовки с учётом источника запроса.
     *
     * <p>Колонка исходного радио исключается только для {@code MANUAL_RADIO}:
     * там {@code BlockEntity} радио уже стоит в мире и иначе блокировал бы
     * создание. Для {@code AUTO_CELL} радио в точке запроса нет, поэтому
     * исключения нет — любая колонка с объектом блокирует площадку.
     *
     * @param level       серверный уровень
     * @param plan        рассчитанный план
     * @param manualRadio {@code true} — ручной путь с исходным радио
     * @return причина отказа или {@code null}
     */
    @Nullable
    public static String checkPreparationZone(ServerLevel level, CampSitePlanner.Plan plan,
                                       boolean manualRadio) {
        BlockPos requestPos = plan.getRequestPos();
        int margin = CampTuning.CAMP_CLEAR_MARGIN;
        int minX = plan.getCenter().getX() - plan.getRadius() - margin;
        int maxX = plan.getCenter().getX() + plan.getRadius() + margin;
        int minZ = plan.getCenter().getZ() - plan.getRadius() - margin;
        int maxZ = plan.getCenter().getZ() + plan.getRadius() + margin;
        int minY = plan.getFloorY() - 1 - CampTuning.CAMP_MAX_HEIGHT_DELTA;
        int maxY = plan.getFloorY() + CampTuning.CAMP_CLEAR_HEADROOM;

        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (manualRadio && x == requestPos.getX() && z == requestPos.getZ()) {
                    continue;
                }
                for (int y = minY; y <= maxY; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (level.getBlockEntity(pos) != null) {
                        return "В зоне подготовки найден объект у " + x + "," + y + "," + z;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Пересечение с существующим лагерем.
     *
     * <p>Площадка лагеря — квадрат {@code center ± radius} по X и Z, поэтому
     * проверяются две проекции раздельно. Конфликт есть, если по обеим осям
     * расстояние между центрами меньше суммы радиусов плюс
     * {@link CampTuning#CAMP_MIN_GAP_BETWEEN}. Это покрывает и диагональное
     * пересечение углами, и лагеря разных размеров.
     *
     * @param level  серверный уровень
     * @param center центр рассчитываемой площадки
     * @param radius радиус лагеря
     * @return причина отказа или {@code null}
     */
    @Nullable
    static String findCampConflict(ServerLevel level, BlockPos center, int radius) {
        CampSavedData data = CampManager.data(level);
        for (CampRecord other : data.getCamps()) {
            int minDistance = radius + other.getRadius() + CampTuning.CAMP_MIN_GAP_BETWEEN;
            int dx = Math.abs(other.getCenter().getX() - center.getX());
            int dz = Math.abs(other.getCenter().getZ() - center.getZ());
            if (dx < minDistance && dz < minDistance) {
                return "Слишком близко к лагерю «" + other.getName() + "»";
            }
        }
        return null;
    }

    /** Результат проверки структур: конфликт, временная недоступность или чисто. */
    public static final class StructureCheck {

        public final String reason;
        public final boolean notReady;

        private StructureCheck(String reason, boolean notReady) {
            this.reason = reason;
            this.notReady = notReady;
        }

        static StructureCheck clear() {
            return new StructureCheck(null, false);
        }

        static StructureCheck conflict(String reason) {
            return new StructureCheck(reason, false);
        }

        static StructureCheck notReady(String reason) {
            return new StructureCheck(reason, true);
        }
    }
}
