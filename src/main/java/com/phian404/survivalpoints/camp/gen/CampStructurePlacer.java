package com.phian404.survivalpoints.camp.gen;

import com.phian404.survivalpoints.camp.model.CampModuleSlot;
import com.phian404.survivalpoints.camp.model.CampPoi;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockIgnoreProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Размещение модуля лагеря из {@link StructureTemplate}.
 *
 * <p>Порядок работы:
 * <ol>
 *     <li>загрузить шаблон по {@link ResourceLocation} через менеджер структур уровня;</li>
 *     <li><b>до размещения</b> найти маркеры — блоки {@code structure_block} с
 *     metadata, применив тот же {@link StructurePlaceSettings}, что и для
 *     размещения: иначе координаты маркеров не совпадут с поворотом;</li>
 *     <li>разместить структуру, игнорируя сами блоки {@code structure_block};</li>
 *     <li>в постобработке убрать маркеры из мира и записать POI в лагерь.</li>
 * </ol>
 *
 * <p><b>Про режим маркера.</b> По документации маркеры — это блоки
 * {@code structure_block} в режиме {@code DATA}. В реальных шаблонах
 * ({@code data/survivalpoints/structures/test_farm.nbt}) они лежат в режиме
 * {@code LOAD}: так их сохраняет редактор структур. Поэтому отбор идёт по
 * факту наличия {@code metadata} с нашим префиксом, а не по
 * {@code StructureMode.DATA} — иначе совместимый шаблон дал бы ноль маркеров.
 */
public final class CampStructurePlacer {

    /** Префикс metadata, который считается точкой интереса лагеря. */
    public static final String POI_PREFIX = "survivalpoints:poi/";

    /** Тип POI клетки пашни (найден сканированием, а не маркером). */
    public static final String FARM_PLOT_TYPE = POI_PREFIX + "farm_plot";

    private CampStructurePlacer() {
    }

    /**
     * Итог размещения модуля.
     *
     * <p>Возвращается вместо исключений: команда и генератор должны показать
     * причину отказа в чате, а не падать. Отсутствующий шаблон — обычная
     * ситуация (не собран датапак), а не аварийная.
     */
    public static final class PlacementResult {

        private final boolean success;
        private final String message;
        private final List<CampPoi> pois;
        private final CampModuleSlot.SlotBounds bounds;

        private PlacementResult(boolean success, String message, List<CampPoi> pois) {
            this(success, message, pois, null);
        }

        private PlacementResult(boolean success, String message, List<CampPoi> pois,
                                CampModuleSlot.SlotBounds bounds) {
            this.success = success;
            this.message = message;
            this.pois = pois;
            this.bounds = bounds;
        }

        private static PlacementResult failure(String message) {
            return new PlacementResult(false, message, List.of(), null);
        }

        public boolean isSuccess() {
            return this.success;
        }

        public String getMessage() {
            return this.message;
        }

        /** Найденные и записанные точки интереса. */
        public List<CampPoi> getPois() {
            return this.pois;
        }

        /** Габарит размещённого слота в мировых координатах (только при успехе). */
        public CampModuleSlot.SlotBounds getBounds() {
            return this.bounds;
        }
    }

    /**
     * Разместить модуль в мире и записать его в лагерь.
     *
     * <p>Слот перезаписывается целиком: старое размещение того же {@code slotId}
     * считается заменённым. POI слота заменяются по той же причине — см.
     * {@link CampRecord#replacePois(String, List)}.
     *
     * @param level    серверный уровень
     * @param data     хранилище лагерей (помечается dirty при успехе)
     * @param record   лагерь
     * @param slotId   id слота внутри лагеря
     * @param moduleId шаблон модуля
     * @param levelY   ярус слота (0 — земля)
     * @param origin   точка размещения (центр габарита шаблона)
     * @param rotation поворот шаблона
     * @return результат размещения
     */
    public static PlacementResult placeModule(ServerLevel level, CampSavedData data, CampRecord record,
                                              String slotId, ResourceLocation moduleId, int levelY,
                                              BlockPos origin, Rotation rotation) {
        return placeModule(level, data, record, slotId, moduleId, levelY, origin, rotation,
                Mirror.NONE);
    }

    /**
     * Разместить модуль с отражением.
     *
     * <p>Отражение нужно модулям, которые стоят у противоположной стены: у
     * мастерской и ангара печь и верстак прижаты к одной стороне, и у левой
     * стены они оказываются у самого забора. Нужно {@link Mirror#FRONT_BACK}
     * (зеркало по X): оно переставляет печь и верстак на другую сторону,
     * не меняя сторону входа — тот по-прежнему смотрит во двор.
     *
     * <p>{@link Mirror#LEFT_RIGHT} здесь не годится: в 1.20.1 при повороте
     * на 180° он меняет местами перед и зад шаблона, из-за чего дощатая
     * ограда оказывается со стороны двора, а верстаки — у задней стены.
     *
     * @param mirror отражение шаблона
     */
    public static PlacementResult placeModule(ServerLevel level, CampSavedData data, CampRecord record,
                                              String slotId, ResourceLocation moduleId, int levelY,
                                              BlockPos origin, Rotation rotation, Mirror mirror) {
        Optional<StructureTemplate> loaded = level.getStructureManager().get(moduleId);
        if (loaded.isEmpty()) {
            return PlacementResult.failure("Шаблон " + moduleId + " не найден");
        }
        StructureTemplate template = loaded.get();
        if (template.getSize().getX() <= 0 || template.getSize().getY() <= 0
                || template.getSize().getZ() <= 0) {
            return PlacementResult.failure("Шаблон " + moduleId + " пуст");
        }

        // Настройки одинаковы для поиска маркеров и для размещения: координаты
        // маркеров, найденные с другими настройками, после поворота уехали бы.
        StructurePlaceSettings settings = newSettings(rotation, mirror);

        // Размещение идёт от УГЛА габарита, а вызывающий думает «поставить в
        // точку». Без поправки шаблон 5×5 от точки (x,z) занимает x..x+4 и
        // уезжает вбок-вперёд на половину своего размера — это и читается как
        // «появилось не перед игроком, а справа чуть впереди». Сдвигаем так,
        // чтобы центр габарита лёг в переданную точку.
        BlockPos placedAt = centerAt(template, settings, origin);

        // Маркеры ищутся от ТОЙ ЖЕ точки, что и размещение. filterBlocks сам
        // применяет поворот и смещение; при другой базе (например, от
        // «центральной» точки вызывающего) координаты маркеров разъехались бы
        // с реальными блоками на половину габарита.
        List<StructureTemplate.StructureBlockInfo> markers =
                template.filterBlocks(placedAt, settings, Blocks.STRUCTURE_BLOCK);

        // knownShape=true — это ключ к тому, чтобы структура не разваливалась.
        // В конце placeInWorld для КАЖДОГО размещённого блока вызывается
        // blockUpdated, который дёргает neighborChanged у всех шести соседей —
        // независимо от флага setBlock. Секция при этом видит недостроенную
        // стену (сосед вдоль оси ещё не поставлен), canSurvive() даёт false,
        // и блок уничтожается вместе с дропом. К концу размещения от стен
        // остаются огрызки — это и выглядит как «три секции ломаются при
        // генерации». Флаг UPDATE_CLIENTS вместо UPDATE_ALL НЕ спасает: он
        // отключает только updateNeighbourShapes внутри setBlock, но не
        // финальный blockUpdated. setKnownShape(true) выключает целиком
        // финальную постобработку placeInWorld (updateShapeAtEdge,
        // updateFromNeighbourShapes и blockUpdated).
        //
        // Цена: формы и зависимые свойства не пересчитываются вообще. Это
        // исправляет следующий проход updateShapes — уже после того, как все
        // блоки стоят на местах.

        StructurePlaceSettings placement = settings.copy()
                .setKnownShape(true)
                .addProcessor(BlockIgnoreProcessor.STRUCTURE_BLOCK);
        // Флаг UPDATE_KNOWN_SHAPE (16) нужен ВМЕСТЕ с setKnownShape(true).
        // setKnownShape отключает только финальную постобработку placeInWorld,
        // а каждый setBlock внутри цикла вставки при отсутствии бита 16 сам
        // выполняет updateNeighbourShapes (см. Level.setBlock: ветка под
        // `(flags & 16) == 0`). Сосед-культура получает updateShape раньше,
        // чем секция увидит актуальный sky light: публикация значений идёт
        // только в LightEngine.runLightUpdates через swapSectionMap, то есть
        // асинхронно, а getLightValue до этого читает visibleSectionData с
        // нулями. CropBlock.canSurvive при getRawBrightness < 8 и
        // !canSeeSky даёт false, BushBlock.updateShape возвращает AIR — посев
        // исчезает прямо внутри placeInWorld.
        boolean placed = template.placeInWorld(level, placedAt, placedAt, placement,
                level.getRandom(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        if (!placed) {
            return PlacementResult.failure("Не удалось разместить " + moduleId);
        }

        BoundingBox box = template.getBoundingBox(settings, placedAt);

        // Направление блоков мода шаблон не поворачивает: TaCZ не переопределяет
        // mirror/rotate, и facing приезжает из файла как есть. Доворачиваем до
        // чистки мебели, чтобы верстак смотрел внутрь комнаты.
        alignModdedFacings(level, box, rotation, mirror);

        // Мебель TaCZ ставим сами и только там, где шаблон её несёт: половины
        // стола шаблон не доносит, а модулю без пары она и не нужна — формула
        // от центра габарита иначе ставила пару в соседнюю комнату.
        enforceModdedFurniture(level, box, rotation, mirror,
                templateHasPair(template, placedAt, settings));

        updateShapes(level, box);

        clearMarkers(level, markers);
        CampModuleSlot.SlotBounds bounds = new CampModuleSlot.SlotBounds(
                box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());

        // Точки двух сортов: явные маркеры шаблона и найденная сканированием
        // пашня. Маркеры идут первыми, чтобы ручная разметка автора модуля
        // имела приоритет над автоматикой.
        List<CampPoi> pois = collectPois(slotId, markers);
        pois.addAll(scanFarmland(level, slotId, bounds, pois));

        record.setModuleSlot(new CampModuleSlot(slotId, moduleId.toString(), levelY,
                origin, rotationDegrees(rotation), bounds));
        record.replacePois(slotId, pois);
        data.setDirty();

        return new PlacementResult(true, "Модуль " + moduleId.getPath() + " размещён",
                List.copyOf(pois), bounds);
    }

    /**
     * Довернуть {@code facing} у блоков модов, которых не поворачивает шаблон.
     *
     * <p>Ваниль применяет к блоку ту же трансформацию, что и к его позиции:
     * {@code state.mirror(mirror).rotate(rotation)}. Блоки TaCZ не
     * переопределяют {@code mirror}/{@code rotate}, поэтому приезжают в мир с
     * направлением из шаблона. Для одиночного верстака это косметика, а для
     * {@code tacz:gun_smith_table} — потеря: это пара {@code part=head/foot},
     * и {@code facing} задаёт, с какой стороны стоит вторая половина. Зеркало
     * переставляет позиции половин, а {@code facing} оставляет прежним;
     * {@code updateShape} пары не находит и стирает обе клетки — стол исчезает
     * из мастерской. Поэтому направление доворачиваем сами, до вызова
     * {@link #updateShapes}: тогда пара на месте и переживает проверку.
     *
     * @param level    уровень
     * @param box      габарит только что вставленного модуля
     * @param rotation поворот вставки
     * @param mirror   отражение вставки
     */
    private static void alignModdedFacings(ServerLevel level, BoundingBox box,
                                           Rotation rotation, Mirror mirror) {
        if (rotation == Rotation.NONE && mirror == Mirror.NONE) {
            return;
        }
        for (BlockPos pos : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(),
                box.maxX(), box.maxY(), box.maxZ())) {
            BlockState state = level.getBlockState(pos);
            if (!state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
                continue;
            }
            if (!"tacz".equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace())) {
                continue;
            }
            Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
            Direction turned = moddedFacing(facing, rotation, mirror);
            if (turned != facing) {
                // Без соседних обновлений: иначе updateShape пары успевает
                // стереть половину до того, как её поправит следующий проход.
                level.setBlock(pos, state.setValue(BlockStateProperties.HORIZONTAL_FACING, turned),
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }
    }

    /**
     * Направление, в котором шаблон должен оставить блок мода после вставки.
     *
     * <p>Ваниль переставляет позиции по {@code rotation} и {@code mirror}, а
     * направление у блока без своих {@code mirror}/{@code rotate} не трогает.
     * Для блока с {@code HORIZONTAL_FACING} эталон — ванильный
     * {@code HorizontalDirectionalBlock.mirror}: зеркало там сводится к
     * повороту на 180° вокруг оси отражения, после чего применяется поворот
     * вставки. Здесь то же самое, но без зависимости от класса блока.
     */
    public static Direction moddedFacing(Direction facing, Rotation rotation, Mirror mirror) {
        return rotation.rotate(mirror.getRotation(facing).rotate(facing));
    }

    /**
     * Направление пары: шаблонное, если клетки с ним сходятся, иначе
     * направление от ноги к голове.
     *
     * <p>Изменение направления — крайний случай (шаблон со парой поперёк
     * {@code facing}): зеркало шаблона так не делает, там половины только
     * меняются местами.
     *
     * @param foot   клетка половины {@code foot}
     * @param head   клетка половины {@code head}
     * @param facing направление из шаблона, уже с зеркалом и поворотом
     * @return направление, при котором пара сходится
     */
    public static Direction gunSmithFacing(BlockPos foot, BlockPos head, Direction facing) {
        if (head.equals(foot.relative(facing)) || foot.equals(head.relative(facing))) {
            return facing;
        }
        return Direction.getNearest(head.getX() - foot.getX(), 0, head.getZ() - foot.getZ());
    }

    /**
     * Какая клетка пары должна считаться ногой при заданном {@code facing}.
     *
     * <p>TaCZ держит голову строго как {@code foot.relative(facing)}. Если
     * клетки стоят наоборот, ногой становится бывшая голова — так пара
     * сходится без разворота стола.
     *
     * @param foot   клетка половины {@code foot}
     * @param head   клетка половины {@code head}
     * @param facing направление из шаблона, уже с зеркалом и поворотом
     * @return клетка, которая станет ногой
     */
    public static BlockPos gunSmithFootCell(BlockPos foot, BlockPos head, Direction facing) {
        return foot.equals(head.relative(facing)) ? head : foot;
    }

    private static BlockState withPart(BlockState state, String wanted) {
        for (Property<?> property : state.getProperties()) {
            if ("part".equals(property.getName())) {
                return withPartValue(state, property, wanted);
            }
        }
        return null;
    }

    private static <T extends Comparable<T>> BlockState withPartValue(BlockState state,
                                                                     Property<T> property,
                                                                     String wanted) {
        for (T value : property.getPossibleValues()) {
            if (wanted.equals(String.valueOf(value))) {
                return state.setValue(property, value);
            }
        }
        return null;
    }

    private static boolean isGunSmithTable(BlockState state) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return "tacz".equals(id.getNamespace()) && "gun_smith_table".equals(id.getPath());
    }

    /** Идентификаторы мебели TaCZ, которую ставим из шаблона вторым проходом. */
    private static final ResourceLocation GUN_SMITH_TABLE_ID =
            new ResourceLocation("tacz", "gun_smith_table");

    private static final ResourceLocation WORKBENCH_A_ID =
            new ResourceLocation("tacz", "workbench_a");

    /**
     * Несёт ли шаблон модуля пару оружейного стола.
     *
     * <p>Мебель ставится по формулам от габарита, а не по клеткам шаблона, и
     * без гейта по типу модуля формула попадала в свободный центр соседнего
     * модуля — отсюда вторая пара в чужой комнате. Ищем блок пары в свежем
     * шаблоне: у модулей без мастерской его нет, у {@code workshop_lvl1} есть.
     * Если мод не загружен, блока в реестре нет и проверка отвечает «нет».
     *
     * @param template  свежий шаблон модуля до вставки
     * @param placedAt  точка вставки шаблона
     * @param settings  настройки вставки
     * @return есть ли в шаблоне хотя бы одна клетка {@code tacz:gun_smith_table}
     */
    private static boolean templateHasPair(StructureTemplate template, BlockPos placedAt,
                                           StructurePlaceSettings settings) {
        Block block = BuiltInRegistries.BLOCK.get(GUN_SMITH_TABLE_ID);
        if (block == Blocks.AIR) {
            return false;
        }
        return !template.filterBlocks(placedAt, settings, block).isEmpty();
    }

    /**
     * Свести мебель TaCZ в габарите модуля и снять её обломки.
     *
     * <p>Стол оружия — два блока, связанные условием «голова ровно по
     * {@code facing} от ноги», и TaCZ стирает половину при первом же соседнем
     * обновлении, если условие нарушено. Шаблон ставит половины по одной и тем
     * самым уничтожает обе, поэтому пара и верстак пишутся заново по формулам
     * от габарита модуля, а не по клеткам шаблона. Всё, что лежит в габарите
     * модуля, но в пару и верстак не вошло, снимается: это обломки шаблона.
     *
     * @param level  серверный уровень
     * @param box    габарит размещённого модуля
     * @param rotation поворот, с которым ставился шаблон
     * @param mirror   отражение, с которым ставился шаблон
     * @param hasPair  несёт ли шаблон пару оружейного стола; без неё в модуле
     *                 ставится только уборка обломков
     */
    private static void enforceModdedFurniture(ServerLevel level, BoundingBox box,
                                               Rotation rotation, Mirror mirror, boolean hasPair) {
        // Пара пишется первой: её клетка занята в шаблоне верстаком для
        // патронов, и обратный порядок оставлял верстак внутри стола.
        Set<BlockPos> wanted = new HashSet<>();
        if (hasPair) {
            placeGunSmithPair(level, box, wanted, rotation, mirror);
            placeWorkbenchA(level, box, wanted, rotation, mirror);
        }
        for (BlockPos pos : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(),
                box.maxX(), box.maxY(), box.maxZ())) {
            BlockState state = level.getBlockState(pos);
            if (!isModdedFurniture(state) || wanted.contains(pos)) {
                continue;
            }
            level.setBlock(pos.immutable(), Blocks.AIR.defaultBlockState(),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        for (BlockPos pos : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(),
                box.maxX(), box.maxY(), box.maxZ())) {
            BlockState state = level.getBlockState(pos);
            if (isModdedFurniture(state)) {
                grassUnder(level, pos.immutable());
            }
        }
        ensureBlockIds(level, box);
    }

    /** Тег {@code BlockEntity} TaCZ с id записи каталога (модель верстака). */
    private static final String BLOCK_ID_TAG = "BlockId";

    /**
     * Проставить {@code BlockId} мебели, у которой его нет.
     *
     * <p>Модель верстака рисует не блокстейт, а рендерер по данным
     * {@code BlockEntity}: {@code GunSmithTableRenderer} берёт {@code getId()}
     * и по нему ищет модель в каталоге TaCZ. Шаблон {@code workshop_lvl1}
     * хранит {@code BlockId} только у {@code tacz:workbench_a}; у половин
     * {@code tacz:gun_smith_table} BlockEntity-данных нет вовсе, поэтому после
     * вставки они получают {@code id == null} — клетки и коллизия есть, а
     * рисунка нет: верстак выглядит невидимым.
     *
     * @param level серверный уровень
     * @param box   габарит модуля
     */
    private static void ensureBlockIds(ServerLevel level, BoundingBox box) {
        for (BlockPos pos : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(),
                box.maxX(), box.maxY(), box.maxZ())) {
            if (isModdedFurniture(level.getBlockState(pos))) {
                ensureBlockId(level, pos);
            }
        }
    }

    private static void ensureBlockId(ServerLevel level, BlockPos pos) {
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity == null) {
            return;
        }
        String stored = entity.saveWithoutMetadata().getString(BLOCK_ID_TAG);
        if (!stored.isEmpty() && !"null".equals(stored)) {
            return;
        }
        ResourceLocation blockId = tableBlockId(level.getBlockState(pos));
        if (blockId == null) {
            return;
        }
        CompoundTag tag = new CompoundTag();
        tag.putString(BLOCK_ID_TAG, blockId.toString());
        entity.load(tag);
        entity.setChanged();
        BlockState state = level.getBlockState(pos);
        level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
    }

    /**
     * Какой записи каталога TaCZ соответствует блок мебели.
     *
     * @param state блокстейт клетки
     * @return id записи ({@code tacz:gun_smith_table} и т.п.) или {@code null}
     */
    @Nullable
    private static ResourceLocation tableBlockId(BlockState state) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (!"tacz".equals(id.getNamespace())) {
            return null;
        }
        return switch (id.getPath()) {
            case "gun_smith_table" -> GUN_SMITH_TABLE_ID;
            case "workbench_a" -> ResourceLocation.parse("tacz:ammo_workbench");
            case "workbench_b" -> ResourceLocation.parse("tacz:attachment_workbench");
            default -> null;
        };
    }

    /** Авторский фронт шаблона мастерской: мебель стоит севернее дощатой стойки. */
    private static final Direction WORKSHOP_FRONT = Direction.NORTH;

    /**
     * Поставить пару оружейного стола и верстак для патронов.
     *
     * <p>Раскладка выводится из трансформации вставки и не читает мир.
     * Шаблон задаёт группу из трёх клеток поперёк авторского фронта: пара на
     * двух левых, верстак на правой. Оси группы совпадают с центром габарита
     * модуля, поэтому клетки считаются арифметикой.
     *
     * <p>Направление пары: TaCZ держит голову как {@code foot.relative(facing)}
     * и стирает половину в {@code updateShape}, если условие нарушено.
     * {@code head == foot.relative(facing)}. Спинка модели — против часовой от
     * {@code facing} (видно в игре: при {@code facing = east} доска смотрела на
     * север, в комнату), и она должна смотреть в дощатую стойку за фронтом.
     * Отсюда {@code facing = front.getCounterClockWise()}: нога восточнее
     * головы при фронте на север, спинка на юг, а клетки пары те же две, что в
     * шаблоне.
     *
     * @param level    серверный уровень
     * @param box      габарит размещённого модуля
     * @param wanted   сюда складываются клетки пары — их проход чистки не трогает
     * @param rotation поворот, с которым ставился шаблон
     * @param mirror   отражение, с которым ставился шаблон
     */
    private static void placeGunSmithPair(ServerLevel level, BoundingBox box, Set<BlockPos> wanted,
                                          Rotation rotation, Mirror mirror) {
        Block block = BuiltInRegistries.BLOCK.get(GUN_SMITH_TABLE_ID);
        if (block == Blocks.AIR) {
            // Мод не загружен (тесты без tacz): в мире таких блоков нет.
            return;
        }
        Direction front = moddedFacing(WORKSHOP_FRONT, rotation, mirror);
        Direction facing = front.getCounterClockWise();
        BlockPos foot = pairFoot(box, front);
        BlockPos head = foot.relative(facing);
        BlockState footState = furnishingState(block, facing, "foot");
        BlockState headState = furnishingState(block, facing, "head");
        if (footState == null || headState == null) {
            return;
        }
        if (!pairCellsFree(level, foot, head) || !box.isInside(foot) || !box.isInside(head)) {
            // Клетки заняты не мебелью: пару вернёт следующий прогон модуля.
            return;
        }
        // Обе половины — до первой соседней проверки: уровень сам дёргает
        // updateNeighbourShapes и стирает вставленную половину.
        level.setBlock(foot, footState, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        level.setBlock(head, headState, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        ensureBlockId(level, foot);
        ensureBlockId(level, head);
        grassUnder(level, foot);
        grassUnder(level, head);
        wanted.add(foot);
        wanted.add(head);
    }

    /**
     * Опорная клетка раскладки: центр габарита модуля на ярусе пола.
     *
     * <p>Шаблон центрирует группу мебели по обеим осям, поэтому центр
     * габарита совпадает с её средней клеткой по X при любых поворотах и
     * отражениях. По глубине средняя клетка сдвинута на один шаг от центра к
     * стойке, то есть в сторону, противоположную фронту, — этот шаг и
     * добавляют вызывающие через {@code front.getOpposite()}.
     *
     * @param box габарит размещённого модуля
     * @return клетка в центре габарита на первом ярусе
     */
    private static BlockPos workshopCenter(BoundingBox box) {
        return new BlockPos((box.minX() + box.maxX()) / 2, box.minY() + 1,
                (box.minZ() + box.maxZ()) / 2);
    }

    /**
     * Клетка ноги пары стола: опорная клетка раскладки на шаг вбок от центра.
     *
     * <p>Пара занимает две клетки из трёх поперёк фронта, и нога стоит в той,
     * что ближе к голове, — на шаг {@code front.getClockWise()} от средней.
     * При фронте на север это клетка восточнее центра, голова — западнее, а
     * верстак — ещё западнее.
     *
     * @param box   габарит размещённого модуля
     * @param front направление фронта модуля в мире
     * @return клетка ноги пары на первом ярусе
     */
    private static BlockPos pairFoot(BoundingBox box, Direction front) {
        return workshopCenter(box).relative(front.getOpposite()).relative(front.getClockWise());
    }

    /**
     * Свободны ли клетки под пару.
     *
     * <p>Воздух и мебель TaCZ считаются свободными: мебель шаблона в этих
     * клетках — обломки прежней раскладки, её всё равно снимает чистка
     * {@code enforceModdedFurniture}.
     *
     * @param level серверный уровень
     * @param foot  клетка ноги
     * @param head  клетка головы
     * @return {@code true}, если обе клетки можно занять парой
     */
    private static boolean pairCellsFree(ServerLevel level, BlockPos foot, BlockPos head) {
        for (BlockPos pos : List.of(foot, head)) {
            BlockState existing = level.getBlockState(pos);
            if (!existing.isAir() && !isModdedFurniture(existing)) {
                return false;
            }
        }
        return true;
    }

    /** Дёрн под мебелью мастерской: пол комнаты остаётся дёрном, а не тропинкой. */
    static void grassUnder(ServerLevel level, BlockPos pos) {
        level.setBlock(pos.below(), Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    /** Состояние мебели TaCZ с заданными {@code facing} и {@code part}; {@code null}, если свойства нет. */
    private static BlockState furnishingState(Block block, Direction facing, String part) {
        BlockState state = block.defaultBlockState();
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            state = state.setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
        }
        return withPart(state, part);
    }

    /**
     * Поставить верстак для патронов справа от фронта модуля.
     *
     * <p>Клетка — вторая от ноги по оси пары, за головой: шаблон держит группу
     * из трёх клеток поперёк фронта, пара занимает две, верстак — крайнюю со
     * стороны, противоположной ноге. При фронте на север голова западнее
     * ноги, значит верстак западнее пары, и игрок у входа видит стол слева,
     * верстак справа. {@code facing} верстака — сам фронт, то есть передом в
     * комнату, спиной к дощатой стойке.
     *
     * @param level    серверный уровень
     * @param box      габарит размещённого модуля
     * @param wanted   сюда складываются занятые клетки
     * @param rotation поворот, с которым ставился шаблон
     * @param mirror   отражение, с которым ставился шаблон
     */
    private static void placeWorkbenchA(ServerLevel level, BoundingBox box, Set<BlockPos> wanted,
                                        Rotation rotation, Mirror mirror) {
        Block block = BuiltInRegistries.BLOCK.get(WORKBENCH_A_ID);
        if (block == Blocks.AIR) {
            return;
        }
        Direction front = moddedFacing(WORKSHOP_FRONT, rotation, mirror);
        Direction facing = front.getCounterClockWise();
        BlockPos foot = pairFoot(box, front);
        BlockPos bench = foot.relative(facing, 2);
        if (!box.isInside(bench) || !pairCellsFree(level, bench, bench)) {
            // Клетка занята не мебелью: вернёт следующий прогон модуля.
            return;
        }
        BlockState state = block.defaultBlockState();
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            state = state.setValue(BlockStateProperties.HORIZONTAL_FACING, front);
        }
        level.setBlock(bench, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        ensureBlockId(level, bench);
        grassUnder(level, bench);
        wanted.add(bench);
    }

    private static boolean isModdedFurniture(BlockState state) {
        return isGunSmithTable(state) || isTaczWorkbench(state);
    }

    private static boolean isTaczWorkbench(BlockState state) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return "tacz".equals(id.getNamespace()) && "workbench_a".equals(id.getPath());
    }

    /**
     * Свести пары оружейного стола по факту и снять половины без пары.
     *
     * <p>Идёт последним проходом генерации: поздние правки (зелень, дорожки,
     * пересчёт форм) ставят блоки с соседними обновлениями, и TaCZ успевает
     * стереть половину стола. Половина без пары не рисуется, но держит
     * коллизию. Шаблона здесь нет, поэтому половину не восстанавливаем, а
     * снимаем: клетку вернёт следующий прогон {@code placeModule}.
     *
     * @param level  серверный уровень
     * @param record лагерь
     */
    public static String debugPair(ServerLevel level, CampRecord record) {
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, CampModuleSlot> e : record.getModuleSlots().entrySet()) {
            CampModuleSlot.SlotBounds b = e.getValue().getBounds();
            int feet = 0;
            int heads = 0;
            StringBuilder cells = new StringBuilder();
            for (BlockPos pos : BlockPos.betweenClosed(b.getMinX(), b.getMinY(), b.getMinZ(),
                    b.getMaxX(), b.getMaxY(), b.getMaxZ())) {
                BlockState state = level.getBlockState(pos);
                if (!isGunSmithTable(state)) {
                    continue;
                }
                cells.append(pos.getX()).append('/').append(pos.getY()).append('/')
                        .append(pos.getZ()).append(' ');
                if ("foot".equals(partOf(state))) {
                    feet++;
                } else {
                    heads++;
                }
            }
            sb.append(e.getKey()).append(":f").append(feet).append("h").append(heads)
                    .append('[').append(cells.toString().trim()).append(']');
        }
        return sb.toString();
    }

    public static void repairModdedFurniture(ServerLevel level, CampRecord record) {
        for (CampModuleSlot slot : record.getModuleSlots().values()) {
            CampModuleSlot.SlotBounds bounds = slot.getBounds();
            BoundingBox box = new BoundingBox(bounds.getMinX(), bounds.getMinY(), bounds.getMinZ(),
                    bounds.getMaxX(), bounds.getMaxY(), bounds.getMaxZ());
            // Огрызки ищем шире габарита: половина, вынесенная парой за пределы
            // модуля, стояла невидимой в стене и в габарит не попадала.
            removeLoneHalves(level, new BoundingBox(bounds.getMinX() - 2, bounds.getMinY() - 1,
                    bounds.getMinZ() - 2, bounds.getMaxX() + 2, bounds.getMaxY() + 1,
                    bounds.getMaxZ() + 2));
            // Раскладку здесь не восстанавливаем: поворот вставки в записи
            // слота хранится в градусах, а зеркало не хранится вовсе. Клетки
            // вернёт следующий прогон placeModule.
            ensureBlockIds(level, box);
        }
    }

    /**
     * Снять половину оружейного стола, у которой нет пары.
     *
     * <p>Пара ищется по четырём горизонтальным соседям, а не по {@code facing}
     * блока: неверное направление не должно отправлять целую пару в мусор.
     *
     * @param level серверный уровень
     * @param box   габарит, в котором искать половины
     */
    private static void removeLoneHalves(ServerLevel level, BoundingBox box) {
        for (BlockPos pos : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(),
                box.maxX(), box.maxY(), box.maxZ())) {
            BlockState state = level.getBlockState(pos);
            if (!isGunSmithTable(state)) {
                continue;
            }
            String part = partOf(state);
            boolean paired = false;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockState other = level.getBlockState(pos.relative(side));
                if (isGunSmithTable(other) && !part.equals(partOf(other))) {
                    paired = true;
                    break;
                }
            }
            if (paired) {
                continue;
            }
            level.setBlock(pos.immutable(), Blocks.AIR.defaultBlockState(),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    /**
     * Значение свойства {@code part} блока.
     *
     * <p>Свойство читается по имени, а не через константу: у TaCZ своя
     * реализация {@code BedPart}, и обращение к ванильному экземпляру дало бы
     * исключение вместо значения.
     *
     * @param state состояние блока
     * @return {@code head}, {@code foot} или пустая строка
     */
    private static String partOf(BlockState state) {
        for (Property<?> property : state.getProperties()) {
            if ("part".equals(property.getName())) {
                return partValue(state, property);
            }
        }
        return "";
    }

    private static <T extends Comparable<T>> String partValue(BlockState state, Property<T> property) {
        return String.valueOf(state.getValue(property));
    }

    /**
     * Настройки размещения, общие для поиска маркеров и для самой вставки.
     *
     * <p>Отражение задаётся вызывающим: угловым модулям (мастерская, ангар)
     * нужно {@link Mirror#FRONT_BACK}, чтобы мебель встала к левой стене. У
     * модулей с направленными элементами (ворота, лестница) отражение по
     * другой оси развернуло бы вход не с той стороны.
     *
     * @param rotation поворот шаблона
     * @param mirror   отражение шаблона
     * @return настройки размещения
     */
    private static StructurePlaceSettings newSettings(Rotation rotation, Mirror mirror) {
        return new StructurePlaceSettings()
                .setRotation(rotation)
                .setMirror(mirror)
                .setIgnoreEntities(true);
    }

    /**
     * Убрать блоки прежнего размещения слота перед повторной вставкой.
     *
     * <p>Нижний слой ({@code minY}) не трогается: в модулях фермы он заменяет
     * собою грунт двора (трава, тропинка, пашня), и снос его в воздух оставил
     * бы в земле яму. Новый модуль всё равно перезапишет этот слой своими
     * блоками.
     *
     * <p>Флаг {@link Block#UPDATE_CLIENTS}: соседей не оповещаем. Массовый
     * {@code neighborChanged} по полуснесённой конструкции — это ровно та
     * ситуация, в которой секции уничтожают себя через {@code canSurvive()}.
     *
     * @param level серверный уровень
     * @param slot  слот, чьи блоки снимаются
     */
    public static void clearSlot(ServerLevel level, CampModuleSlot slot) {
        CampModuleSlot.SlotBounds bounds = slot.getBounds();
        for (int y = bounds.getMinY() + 1; y <= bounds.getMaxY(); y++) {
            for (int x = bounds.getMinX(); x <= bounds.getMaxX(); x++) {
                for (int z = bounds.getMinZ(); z <= bounds.getMaxZ(); z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!level.getBlockState(pos).isAir()) {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
    }

    /**
     * Снять створку ворот лагеря и обе её половины.
     *
     * <p>Створка не принадлежит слотам модулей, поэтому {@link #clearSlot} её
     * не касается: без отдельного метода снос лагеря оставлял бы в воздухе
     * висящую дверь. Верхняя половина снимается первой — {@code DoorBlock}
     * при разрушении нижней уничтожает верхнюю сам, но обратный порядок дал бы
     * дроп и лишние обновления соседей.
     *
     * @param level серверный уровень
     * @param gate  нижняя половина створки ({@code null} — ворот нет)
     */
    public static void clearGateLeaf(ServerLevel level, @Nullable BlockPos gate) {
        if (gate == null) {
            return;
        }
        if (level.getBlockState(gate.above()).getBlock() instanceof DoorBlock) {
            level.setBlock(gate.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        if (level.getBlockState(gate).getBlock() instanceof DoorBlock) {
            level.setBlock(gate, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    /**
     * Угол размещения, при котором центр габарита попадает в {@code target}.
     *
     * <p>{@code placeInWorld} трактует {@code origin} как угол, а не центр:
     * шаблон 5×5 от точки {@code (x,z)} занимает {@code x..x+4}, то есть
     * уезжает вбок и вперёд на половину размера. Эта поправка убирает такой
     * сдвиг, чтобы вызывающий думал точкой, а не углом.
     *
     * <p><b>Смещение берётся как центр габарита, а не половина его ширины.</b>
     * Это принципиально: у повёрнутого шаблона габарит может уйти в
     * отрицательные координаты. Для {@code farm_lvl1} (5×5) при повороте на
     * 180° {@code getBoundingBox} даёт {@code min = -4, max = 0}, поэтому
     * «половина ширины» равна {@code (0 - (-4)) / 2 = +2}, и модуль уезжал бы
     * на 2 блока вбок и вперёд — то есть за периметр. Центр габарита в этом
     * случае {@code (-4 + 0) / 2 = -2}, и поправка остаётся верной при любом
     * повороте.
     *
     * @param template шаблон
     * @param settings настройки размещения (с поворотом)
     * @param target   точка, куда должен попасть центр
     * @return угол размещения
     */
    private static BlockPos centerAt(StructureTemplate template, StructurePlaceSettings settings,
                                     BlockPos target) {
        BoundingBox probe = template.getBoundingBox(settings, BlockPos.ZERO);
        int centerX = (probe.minX() + probe.maxX()) / 2;
        int centerZ = (probe.minZ() + probe.maxZ()) / 2;
        return target.offset(-centerX, 0, -centerZ);
    }

    /**
     * Пересчитать формы и зависимые свойства блоков в прямоугольной области.
     *
     * <p>Нужен для застройки, которую генератор ставит напрямую, минуя
     * {@link StructureTemplate}: периметр лагеря. {@code SectionBlock} держит
     * в состоянии языки соединения, {@code StackedSectionBlock} — вертикальное
     * сшивание, {@code WireSectionBlock} — концы линии и стойку. Все они
     * считаются только в {@code updateShape}/{@code getStateForPlacement},
     * поэтому без этого прохода стены выглядят разомкнутыми: секции не
     * примыкают к опорам, на торцах остаются рейки, а проволока рисуется
     * с обрезанными концами.
     *
     * <p>Вызывать после того, как расставлены и периметр, и модули: стены
     * вышки должны сшиться с панелями лагеря в тех клетках, где они
     * соприкасаются.
     *
     * @param level серверный уровень
     * @param minX  западная граница (включительно)
     * @param minY  нижняя граница (включительно)
     * @param minZ  северная граница (включительно)
     * @param maxX  восточная граница (включительно)
     * @param maxY  верхняя граница (включительно)
     * @param maxZ  южная граница (включительно)
     */
    public static void refreshShapes(ServerLevel level, int minX, int minY, int minZ,
                                     int maxX, int maxY, int maxZ) {
        updateShapes(level, new BoundingBox(minX, minY, minZ, maxX, maxY, maxZ));
    }

    /**
     * Пересчитать формы и зависимые свойства всех блоков области.
     *
     * <p>Нужно потому, что размещение идёт с {@code setKnownShape(true)}:
     * ванильная постобработка {@code placeInWorld} отключена целиком
     * (см. комментарий у {@code placeInWorld}), поэтому ни {@code updateShape},
     * ни {@code blockUpdated} при размещении не вызываются. Без этого прохода
     * секции остались бы с нулевыми свойствами языков и без вертикального
     * сшивания — визуально «недорисованными».
     *
     * <p>Порядок обхода — снизу вверх: {@code updateShape} у
     * {@code StackedSectionBlock} смотрит на блоки сверху и снизу, поэтому
     * нижние ярусы должны быть пересчитаны раньше верхних.
     *
     * @param level серверный уровень
     * @param box   габарит области, где нужно пересчитать формы
     */
    private static void updateShapes(ServerLevel level, BoundingBox box) {
        for (int y = box.minY(); y <= box.maxY(); y++) {
            for (int x = box.minX(); x <= box.maxX(); x++) {
                for (int z = box.minZ(); z <= box.maxZ(); z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir()) {
                        continue;
                    }
                    // Культуры пропускаются: единственное их свойство — AGE,
                    // «сшивать» нечего, а canSurvive зависит от освещения.
                    // Во время генерации sky light секции ещё не опубликован
                    // (visibleSectionData обновляется только в
                    // LightEngine.runLightUpdates), поэтому updateShape снёс бы
                    // и жизнеспособный посев. Выживание проверит ванильный
                    // neighborChanged/randomTick, когда свет станет актуальным.
                    if (state.getBlock() instanceof CropBlock) {
                        continue;
                    }
                    // Блоки чужих модов пропускаются: их updateShape — не
                    // «сшить свойства с соседом», а собственная логика
                    // соединения. У оружейного стола TaCZ updateShape
                    // превращает соседнюю половину в свою (part=foot), и один
                    // проход по области оставляет в мире три foot подряд без
                    // head: пара разваливается, стол рисуется куском и
                    // «спиной» к двору. Пара ставится заново в
                    // {@code enforceModdedFurniture}, после всех проходов
                    // обновления форм, поэтому пересчёт её не ломает. Свои
                    // блоки (survivalpoints) и ванильные проходят: секциям
                    // забора нужен пересчёт сторон, иначе полотно не цепляется
                    // при генерации.
                    String ns = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace();
                    if (!"minecraft".equals(ns) && !"survivalpoints".equals(ns)) {
                        continue;
                    }
                    // Соседей НЕ оповещаем: каждый блок области всё равно
                    // попадёт в этот же цикл и пересчитает себя сам, а лишний
                    // neighborChanged у секции — это ещё один шанс сработать
                    // canSurvive() и уничтожить блок.
                    BlockState updated = state;
                    for (Direction dir : Direction.values()) {
                        updated = updated.updateShape(dir, level.getBlockState(pos.relative(dir)),
                                level, pos, pos.relative(dir));
                    }
                    if (updated != state) {
                        level.setBlock(pos, updated, Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
    }

    /**
     * Собрать POI из маркеров. Позиции в {@code info.pos()} уже мировые:
     * {@link StructureTemplate#filterBlocks(BlockPos, StructurePlaceSettings, Block)}
     * сам применил поворот и смещение.
     */
    private static List<CampPoi> collectPois(String slotId,
                                             List<StructureTemplate.StructureBlockInfo> markers) {
        List<CampPoi> pois = new ArrayList<>();
        for (StructureTemplate.StructureBlockInfo info : markers) {
            String metadata = metadataOf(info);
            if (metadata == null || !metadata.startsWith(POI_PREFIX)) {
                continue;
            }
            pois.add(new CampPoi(slotId, metadata, info.pos()));
        }
        return pois;
    }

    /**
     * Найти пашню внутри габарита слота и превратить её в POI {@code farm_plot}.
     *
     * <p>Автор модуля не обязан вручную расставлять маркер на каждую грядку:
     * пашня в шаблоне уже размечена блоками {@link Blocks#FARMLAND}. Скан идёт
     * по <b>всему габариту</b>, а не только по нижнему слою: в {@code farm_lvl2}
     * пашня лежит в том же ярусе, но проверка по одному слою сломалась бы на
     * многоярусных модулях. Горизонтальные границы ({@code minX..maxX},
     * {@code minZ..maxZ}) берутся из габарита, поэтому лишнего не сканируется.
     *
     * <p>Сверху не проверяется: грядка — это сам блок пашни, а не то, что на
     * ней посажено. Пустая пашня и пашня с пшеницей равнозначны.
     *
     * @param level  серверный уровень
     * @param slotId id слота
     * @param bounds габарит слота
     * @param known  уже собранные точки: дубли по координате не добавляются
     * @return новые точки пашни
     */
    private static List<CampPoi> scanFarmland(ServerLevel level, String slotId,
                                              CampModuleSlot.SlotBounds bounds,
                                              List<CampPoi> known) {
        List<CampPoi> found = new ArrayList<>();
        for (int y = bounds.getMinY(); y <= bounds.getMaxY(); y++) {
            for (int x = bounds.getMinX(); x <= bounds.getMaxX(); x++) {
                for (int z = bounds.getMinZ(); z <= bounds.getMaxZ(); z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!level.getBlockState(pos).is(Blocks.FARMLAND)) {
                        continue;
                    }
                    if (containsAt(known, pos) || containsAt(found, pos)) {
                        continue;
                    }
                    found.add(new CampPoi(slotId, FARM_PLOT_TYPE, pos));
                }
            }
        }
        return found;
    }

    /** Есть ли в наборе точка с такой координатой. */
    private static boolean containsAt(List<CampPoi> pois, BlockPos pos) {
        for (CampPoi poi : pois) {
            if (poi.getPos().equals(pos)) {
                return true;
            }
        }
        return false;
    }

    /** metadata из NBT блока-маркера; {@code null}, если пусто. */
    @Nullable
    private static String metadataOf(StructureTemplate.StructureBlockInfo info) {
        CompoundTag nbt = info.nbt();
        if (nbt == null) {
            return null;
        }
        String metadata = nbt.getString("metadata");
        return metadata.isEmpty() ? null : metadata;
    }

    /**
     * Убрать маркеры из мира.
     *
     * <p>Обычно чистить нечего: {@link BlockIgnoreProcessor#STRUCTURE_BLOCK}
     * не даёт им встать в мир. Проверка оставлена как страховка — если
     * процессор когда-нибудь уберут из настроек, служебные блоки не останутся
     * висеть в лагере.
     */
    private static void clearMarkers(ServerLevel level,
                                     List<StructureTemplate.StructureBlockInfo> markers) {
        for (StructureTemplate.StructureBlockInfo info : markers) {
            BlockPos pos = info.pos();
            BlockState state = level.getBlockState(pos);
            if (state.is(Blocks.STRUCTURE_BLOCK) || state.is(Blocks.STRUCTURE_VOID)) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
    }

    /** Градусы поворота в ванильный {@link Rotation}. */
    public static Rotation rotationFromDegrees(int degrees) {
        return switch (degrees) {
            case 90 -> Rotation.CLOCKWISE_90;
            case 180 -> Rotation.CLOCKWISE_180;
            case 270, -90 -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }

    /** Ванильный {@link Rotation} в градусы (0/90/180/270) — для NBT слота. */
    public static int rotationDegrees(Rotation rotation) {
        return switch (rotation) {
            case CLOCKWISE_90 -> 90;
            case CLOCKWISE_180 -> 180;
            case COUNTERCLOCKWISE_90 -> 270;
            default -> 0;
        };
    }

}