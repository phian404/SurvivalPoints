package com.phian404.survivalpoints.camp.gen;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.CampTents;
import com.phian404.survivalpoints.camp.CampTuning;
import com.phian404.survivalpoints.camp.block.CampGateBlock;
import com.phian404.survivalpoints.camp.block.fence.PostBlock;
import com.phian404.survivalpoints.camp.block.fence.SectionBlock;
import com.phian404.survivalpoints.camp.block.fence.WireSectionBlock;
import com.phian404.survivalpoints.camp.blockentity.CampRadioBlockEntity;
import com.phian404.survivalpoints.camp.farm.FarmUpgradeRules;
import com.phian404.survivalpoints.camp.layout.CampModuleFootprint;
import com.phian404.survivalpoints.camp.layout.CampModuleGrid;
import com.phian404.survivalpoints.camp.layout.CampPathLayout;
import com.phian404.survivalpoints.camp.layout.CampShape;
import com.phian404.survivalpoints.camp.layout.CampWallPlan;
import com.phian404.survivalpoints.camp.layout.CampWatchtowerLayout;
import com.phian404.survivalpoints.camp.layout.CampWorkshopLayout;
import com.phian404.survivalpoints.camp.model.CampModuleSlot;
import com.phian404.survivalpoints.camp.model.CampPoi;
import com.phian404.survivalpoints.camp.model.CampPost;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSavedData;
import com.phian404.survivalpoints.camp.site.CampSitePlanner;
import com.phian404.survivalpoints.camp.terrain.CampTerrainEditor;
import com.phian404.survivalpoints.camp.terrain.CampTrees;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;


import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.phian404.survivalpoints.camp.CampTuning.FARM_MODULE_LVL1;
import static com.phian404.survivalpoints.camp.CampTuning.FARM_MODULE_LVL2;
import static com.phian404.survivalpoints.camp.CampTuning.FARM_SLOT;
import static com.phian404.survivalpoints.camp.CampTuning.STORAGE_MODULE;
import static com.phian404.survivalpoints.camp.CampTuning.STORAGE_SLOT;
import static com.phian404.survivalpoints.camp.CampTuning.WAREHOUSE_MODULE;
import static com.phian404.survivalpoints.camp.CampTuning.WAREHOUSE_SLOT;
import static com.phian404.survivalpoints.camp.CampTuning.WATCHTOWER_MODULE;
import static com.phian404.survivalpoints.camp.CampTuning.WATCHTOWER_SLOT;
import static com.phian404.survivalpoints.camp.CampTuning.WORKSHOP_MODULE;
import static com.phian404.survivalpoints.camp.CampTuning.WORKSHOP_SLOT_PREFIX;

/**
 * Генерация материального лагеря по плану {@link CampSitePlanner}.
 *
 * <p>Состав лагеря:
 * <ol>
 *     <li>радио-вышка-якорь в центре;</li>
 *     <li>периметр из опор и секций по спеке v1.1.7-final, с воротами на юге;</li>
 *     <li>слот вышки ({@code watchtower}) в северо-западном углу;</li>
 *     <li>слот фермы ({@code farm}) — всегда, южнее склада, с резервом под {@code farm_lvl2}.</li>
 * </ol>
 *
 * <p>Вызывается строго после успешной проверки участка
 * ({@link CampSitePlanner#plan}): здесь уже нет причин отказа — только застройка.
 */
public class CampGenerator {

    /**
     * Рабочие станции TaCZ, под которыми в мастерской нужен дёрн.
     *
     * <p>В 1.2.0 это {@code gun_smith_table}, три варианта верстака
     * {@code workbench_a/b/c} и ящики с патронами {@code ammo_storage*}.
     * Проверяется пространство имён вместе с именем пути: блоки мода без
     * верстака (pegboard, витрина) дёрн под собой не получают.
     */
    private static final Set<String> TACZ_WORKBENCHES = Set.of(
            "gun_smith_table", "workbench_a", "workbench_b", "workbench_c",
            "ammo_storage", "ammo_storage_gold", "ammo_storage_diamond");

    /**
     * Высота периметра в блоках над полом двора.
     *
     * <p>4 = два яруса панелей (0, 1), ярус проволоки (2) и проволока над
     * воротами (3). Значение нужно только для области пересчёта форм: он
     * должен покрыть самый верхний блок застройки.
     */
    private static final int PERIMETER_HEIGHT = 4;

    /** Сколько клеток наружу выкладывается подход к воротам. */
    private static final int APPROACH_LENGTH = 1;

    /** На сколько клеток вниз подсыпать землю под опорой, если под ней воздух. */
    private static final int POST_BASE_DEPTH = 3;

    /** Вышка 5×8×5 — модуль в углу периметра. */
    private static final ResourceLocation WATCHTOWER_ID = ResourceLocation.parse(WATCHTOWER_MODULE);

    /** Ферма lvl1: модуль 5×5×5. */
    private static final ResourceLocation FARM_LVL1_ID = ResourceLocation.parse(FARM_MODULE_LVL1);

    /** Ферма lvl2: модуль 5×5×5 — тот же габарит, резерв под неё совпадает с lvl1. */
    private static final ResourceLocation FARM_LVL2_ID = ResourceLocation.parse(FARM_MODULE_LVL2);

    /** Склад: боковая секция фермы 5×5×5 с бочками и верстаком. */
    private static final ResourceLocation STORAGE_ID = ResourceLocation.parse(STORAGE_MODULE);
    private static final ResourceLocation WAREHOUSE_ID = ResourceLocation.parse(WAREHOUSE_MODULE);

    /** Мастерская: одиночная комната 5×5. */
    private static final ResourceLocation WORKSHOP_ID = ResourceLocation.parse(WORKSHOP_MODULE);

    private CampGenerator() {
    }

    /**
     * Подготовить площадку под застройку: выровнять рельеф о плану.
     *
     * <p>Вызывается ровно один раз — из {@code CampManager.createCamp} до
     * записи лагеря. Здесь уже нет причин отказа: план рассчитан, зона
     * подготовки проверена на {@code BlockEntity}.
     *
     * <p>Порядок: удаление деревьев → по клеткам расчистка → подсыпка →
     * поверхность → срез.
     *
     * <p>Деревья удаляются до выравнивания, иначе крона осталась бы висеть
     * после среза холма, а ствол оказался бы внутри подсыпаемого столбца и
     * торчал из нового пола. Признак «дерево в зоне» — ствол, а не листва:
     * крона соседнего дерева может накрыть площадку, не касаясь её стволом,
     * и такое дерево остаётся.
     *
     * <p>Все клетки двора выравниваются одинаково. Радио-якорь игрока стоит в
     * {@code requestPos} и всё равно переносится в {@link #radioPos} при
     * генерации ({@link #placeRadio}), поэтому на время выравнивания он
     * снимается: запись лагеря создаётся позже и удаление блока ничего не
     * распускает. Колонка нового якоря тоже пуста — блок там ещё не стоит.
     *
     * @param level серверный уровень
     * @param plan  план застройки
     */
    public static void prepareTerrain(ServerLevel level, CampSitePlanner.Plan plan) {
        int floorY = plan.getFloorY();
        int side = plan.getSide();
        int clearTop = floorY + CampTuning.CAMP_CLEAR_HEADROOM;

        // Исходный якорь снимается здесь, а не в placeRadio: иначе на новом
        // ярусе он оказался бы внутри подсыпки или попал под срез. Снимается
        // только настоящий camp_radio — прочие блоки в requestPos не трогаются.
        BlockPos requestPos = plan.getRequestPos();
        if (level.getBlockState(requestPos).is(ModBlocks.CAMP_RADIO.get())) {
            level.setBlock(requestPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }

        // Деревья — до любого выравнивания: см. javadoc метода. Решение
        // используется всей остальной подготовкой: снесённые блоки уже
        // удалены, а сохранённые деревья нельзя задевать очисткой.
        CampTrees.TreeDecision trees = CampTrees.removeObstructingTrees(level, plan);

        // Выравнивается двор плюс клетка за забором: за пределами формы рельеф
        // остаётся как был, иначе двор снова растягивался бы в квадрат.
        CampShape cleared = plan.getShape().withGap(1);
        for (int lx = 0; lx < side; lx++) {
            for (int lz = 0; lz < side; lz++) {
                if (!cleared.contains(lx, lz)) {
                    continue;
                }
                BlockPos column = plan.localToWorld(lx, lz, floorY);
                int surfaceY = plan.cellSurfaceY(lx, lz);
                int groundY = surfaceY - 1;

                // 1. Расчистка: цветы и прочая мягкая растительность.
                //    Цветы в 1.20.1 возвращают canBeReplaced() == false, поэтому
                //    без проверки blocksMotion() они пережили бы выравнивание.
                //    Брёвна и листва здесь не трогаются: судьбу деревьев решает
                //    removeObstructingTrees, и сохранённое дерево не должно
                //    терять часть кроны от границы двора.
                for (int y = groundY + 1; y <= clearTop; y++) {
                    BlockPos pos = new BlockPos(column.getX(), y, column.getZ());
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir()) {
                        continue;
                    }
                    if (state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES)) {
                        continue;
                    }
                    if (!state.getFluidState().isEmpty()
                            || state.canBeReplaced() || !state.blocksMotion()) {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                }

                // 2. Подсыпка: низкие клетки поднимаются до уровня двора.
                for (int y = groundY + 1; y <= floorY - 2; y++) {
                    level.setBlock(new BlockPos(column.getX(), y, column.getZ()),
                            Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
                }

                // 3. Срез: возвышенности снимаются до уровня двора.
                for (int y = floorY; y <= groundY; y++) {
                    level.setBlock(new BlockPos(column.getX(), y, column.getZ()),
                            Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }

                // 4. Поверхность: возвращаем исходный блок (трава, песок) на
                //    floorY - 1, чтобы двор не выглядел голой насыпью.
                BlockState surface = plan.cellSurfaceState(lx, lz);
                if (surface != null && !surface.isAir()) {
                    level.setBlock(new BlockPos(column.getX(), floorY - 1, column.getZ()),
                            surface, Block.UPDATE_CLIENTS);
                }
            }
        }

        CampTerrainEditor.prepareEdges(level, plan, trees);
    }

    /**
     * Построить материальную часть лагеря по плану.
     *
     * <p>Порядок: пол двора (дорожки и подсыпка), периметр, модули, якорь.
     * Модули ставятся последними: у вышки собственный пол на {@code y=0}, и
     * подсыпка двора не должна лечь поверх него.
     *
     * <p>Выравнивание рельефа здесь не выполняется: площадка уже подготовлена
     * в {@link #prepareTerrain} до записи лагеря.
     *
     * @param level  серверный уровень
     * @param plan   план застройки (проверка участка уже прошла)
     * @param record лагерь, уже добавленный в {@link CampSavedData}
     */
    public static void generate(ServerLevel level, CampSitePlanner.Plan plan, CampRecord record) {
        // Отдельного блока-якоря в лагере нет: якорь записи — центр двора,
        // где стоит костёр. Радио-блок, которым игрок основал лагерь, снят
        // ещё в prepareTerrain, чтобы не мешать выравниванию площадки.
        record.setAnchor(plan.getCenter());
        record.setCenter(plan.getCenter());
        record.setRadius(plan.getRadius());
        record.setGatePos(plan.getGatePos());
        // Двор — это клетки формы, а не квадрат: палатки, территория и AI
        // проверяются по этой записи, иначе на ступенчатом обводе они уедут
        // за забор.
        record.setCourtyard(plan.getWorldShape());

        generatePerimeter(level, plan);
        placeDefaultModules(level, plan, record);
        // Верстаки TaCZ стоят в мастерской на каменном полу: под ними должен
        // быть дёрн, иначе рабочее место выглядит вырезанным из пола.
        grassUnderWorkbenches(level, plan);
        // Забор между опорами вышки — только после модулей: шаблон вышки
        // приносит на линию стены воздух и стёр бы панели, поставленные раньше.
        // Сторона — последняя клетка периметра, как у остальных стен: с
        // getSide() забор южной и восточной стен уезжал на клетку наружу.
        placeTowerFence(level, plan, plan.getFloorY());
        faceTowerLadderToCenter(level, plan);
        sealWall(level, plan, plan.getFloorY());
        // И последним — по всему обводу: клетки, которых в плане нет вовсе,
        // прежний проход не видел, а шаблоны и рельеф оставляют там дыры.
        sealOutline(level, plan, plan.getFloorY());
        // И последнее в линии забора: довести стену до грани основания вышки,
        // если обвод упирается в её открытую грань.
        sealOpenSlots(level, plan, plan.getFloorY());

        // Пересчёт форм по всей площадке — после того, как стоят и периметр,
        // и модули. Секции держат языки и вертикальное сшивание в состоянии,
        // и без этого прохода стены выглядят разомкнутыми: панели не
        // примыкают к опорам, на торцах остаются рейки. Порядок важен —
        // панели лагеря должны увидеть стены вышки, с которыми соприкасаются
        // в углу площадки, поэтому проход идёт после размещения модулей.
        refreshAllShapes(level, plan);

        generatePaths(level, plan, record);
        placeGateApron(level, plan);
        placeCampfire(level, plan);
        // Зелень последней: дерево-модуль и костная мука по двору. Дорожки,
        // полы и пашня к этому моменту уже стоят, поэтому мука ложится только
        // на свободный дёрн и ничего не проращивает сквозь постройки.
        CampGreening.apply(level, plan);
        // Пол под палатками — последним из «настилов»: сетка дорожек, пятачок
        // у калитки и костёр кладут dirt_path, не зная о палатках, а зелень
        // сажает траву. Снимаем их из 3×3-следа и оставляем голую землю.
        CampTents.trimTentFloors(level, plan);
        pathToWatchtowerLadder(level, plan);
        furnishWatchtower(level, plan);
        // Последним: проволока, под которой нет полотна, висит в воздухе —
        // на скриншотах это обрывки над дорожкой и за последней опорой.
        pruneDanglingWires(level, plan, plan.getFloorY());
        // И наконечники на опоры: их место освобождается только после того, как
        // вышка и шаблоны встали — иначе оголовок ушёл бы внутрь башни.
        placePostTips(level, plan, plan.getFloorY());
        // И порог калитки: он должен быть тропинкой в конце генерации, а не
        // только на момент постановки створки. Поздние проходы (зелень,
        // пересчёт форм, перегенерация соседнего слота) меняют грунт под
        // дверью, и она слетает при первом же обновлении соседей.
        restoreGateThreshold(level, plan);
        // И мебель TaCZ напоследок: пары оружейного стола сходятся, осиротевшие
        // половины (не рисуются, но держат коллизию) сняты.
        CampStructurePlacer.repairModdedFurniture(level, record);
    }

    /**
     * Тропинка под калиткой и живая створка в конце генерации.
     *
     * <p>Дверь стоит на {@code dirt_path}: она на 1/16 блока ниже дёрна, и
     * ванильная дверь на ней не держится — {@link CampGateBlock} разрешает
     * такую опору явно. Но если грунт под створкой позже заменить, дверь
     * всё равно исчезнет при обновлении блока снизу. Поэтому порог
     * восстанавливается после всех проходов, а пропавшая створка ставится
     * заново — проём не должен остаться открытым.
     *
     * @param level серверный уровень
     * @param plan  план застройки
     */
    private static void restoreGateThreshold(ServerLevel level, CampSitePlanner.Plan plan) {
        BlockPos gate = plan.getGatePos();
        BlockPos ground = gate.below();
        // Only the gate-path block survives under the door: vanilla dirt_path
        // schedules a decay tick on the next update and reverts to plain dirt.
        if (!level.getBlockState(ground).is(ModBlocks.CAMP_GATE_PATH.get())) {
            level.setBlock(ground, ModBlocks.CAMP_GATE_PATH.get().defaultBlockState(),
                    Block.UPDATE_CLIENTS);
        }
        if (level.getBlockState(gate).isAir() && level.getBlockState(gate.above()).isAir()) {
            placeGateLeaf(level, gate, plan.getGateFacing(), DoorHingeSide.LEFT);
        }
    }

    /**
     * Пятачок перед калиткой: три клетки в ширину, одна в глубину.
     *
     * <p>Дверь открывается наружу, и без пятачка игрок выходил из лагеря прямо
     * в траву. Ширина — три клетки по центру проёма, глубина — одна, сразу за
     * линией стены. Высота берётся по карте высот: за обводом рельеф не
     * выровнен, и дорожка не должна висеть в воздухе или тонуть в склоне.
     *
     * @param level серверный уровень
     * @param plan  план застройки
     */
    private static void placeGateApron(ServerLevel level, CampSitePlanner.Plan plan) {
        CampWallPlan.Gate gate = plan.getWall().gate();
        if (gate == null) {
            return;
        }
        CampShape.Segment segment = gate.segment();
        CampShape.Side out = segment.side();
        int center = gate.center();
        for (int i = center - 1; i <= center + 1; i++) {
            // Стена и её отрезки живут в локальных координатах плана.
            BlockPos target = plan.localToWorld(segment.xAt(i) + out.dx(),
                    segment.zAt(i) + out.dz(), plan.getFloorY());
            BlockPos ground = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    new BlockPos(target.getX(), level.getMinBuildHeight(), target.getZ())).below();
            BlockState state = level.getBlockState(ground);
            if (state.isAir() || !state.getFluidState().isEmpty()) {
                continue;
            }
            level.setBlock(ground, Blocks.DIRT_PATH.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    /** Клетки проёма ворот: их проволока держится на раме, а не на панели. */
    private static Set<Long> gateCells(CampSitePlanner.Plan plan) {
        Set<Long> cells = new HashSet<>();
        CampWallPlan.Gate gate = plan.getWall().gate();
        if (gate != null) {
            CampShape.Segment segment = gate.segment();
            for (int i = gate.from(); i <= gate.to(); i++) {
                cells.add(cellKey(segment.xAt(i), segment.zAt(i)));
            }
        }
        return cells;
    }

    /**
     * Снять проволоку, под которой нет панели или опоры.
     *
     * <p>Секция может висеть на пустом ярусе, поэтому линия забора не рвётся
     * сама: конец проволоки за последней опорой остаётся в воздухе. Проволока
     * над створкой ворот — не обрывок, её держит рама проёма.
     */
    private static void pruneDanglingWires(ServerLevel level, CampSitePlanner.Plan plan,
                                           int floorY) {
        Set<Long> gate = gateCells(plan);
        int side = plan.getSide();
        for (int lx = -1; lx <= side; lx++) {
            for (int lz = -1; lz <= side; lz++) {
                BlockPos wire = plan.localToWorld(lx, lz, floorY + 2);
                if (!(level.getBlockState(wire).getBlock() instanceof WireSectionBlock)) {
                    continue;
                }
                if (gate.contains(cellKey(lx, lz))) {
                    continue;
                }
                if (isWallBlock(level.getBlockState(plan.localToWorld(lx, lz, floorY)))) {
                    continue;
                }
                level.setBlock(wire, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    /**
     * Пересчитать формы всех блоков лагеря.
     *
     * <p>Область берётся с запасом в один блок по горизонтали и на всю высоту
     * застройки: {@code updateShape} секции смотрит на соседей вдоль своей оси,
     * а значит панель на краю должна увидеть опору, стоящую внутри площадки.
     * Запас снизу не нужен — под полом двора лежит грунт, но верхний блок
     * грунта тоже участвует в пересчёте, поэтому {@code minY} на блок ниже пола.
     *
     * @param level серверный уровень
     * @param plan  план
     */
    private static void refreshAllShapes(ServerLevel level, CampSitePlanner.Plan plan) {
        // Локальные углы после поворота планировки больше не совпадают с
        // мировыми минимумом и максимумом: при развороте на 90° «северо-запад»
        // уходит на другой конец света. Поэтому область собирается по всем
        // четырём углам — так она остаётся корректной при любом повороте.
        int last = plan.getSide() - 1;
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (int corner = 0; corner < 4; corner++) {
            int localX = (corner & 1) == 0 ? 0 : last;
            int localZ = (corner & 2) == 0 ? 0 : last;
            BlockPos world = plan.localToWorld(localX, localZ, plan.getFloorY());
            minX = Math.min(minX, world.getX());
            maxX = Math.max(maxX, world.getX());
            minZ = Math.min(minZ, world.getZ());
            maxZ = Math.max(maxZ, world.getZ());
        }

        CampStructurePlacer.refreshShapes(level,
                minX - 1, plan.getFloorY() - 1, minZ - 1,
                maxX + 1, plan.getFloorY() + PERIMETER_HEIGHT, maxZ + 1);
    }

    /**
     * Костёр в центре двора.
     *
     * <p>Костёр стоит на блоке травы, вокруг него восемь тропинок — площадка
     * 3×3, к которой подходит дорожка от ворот. Остальной резерв модуля
     * ({@link CampModuleGrid#CAMPFIRE_SIZE} клеток) пока пуст: у костра
     * владелец лагеря выставит своё.
     *
     * @param level серверный уровень
     * @param plan  план
     */
    private static void placeCampfire(ServerLevel level, CampSitePlanner.Plan plan) {
        int floorY = plan.getFloorY();
        int centerX = plan.getCampfireLocalX();
        int centerZ = plan.getCampfireLocalZ();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos ground = plan.localToWorld(centerX + dx, centerZ + dz, floorY - 1);
                BlockState state = dx == 0 && dz == 0
                        ? Blocks.GRASS_BLOCK.defaultBlockState()
                        : Blocks.DIRT_PATH.defaultBlockState();
                level.setBlock(ground, state, Block.UPDATE_ALL);
            }
        }
        BlockPos fire = plan.localToWorld(centerX, centerZ, floorY);
        level.setBlock(fire, Blocks.CAMPFIRE.defaultBlockState(), Block.UPDATE_ALL);
    }

    /**
     * Дорожки двора: от ворот к костру и ответвление к входу фермы.
     *
     * <p>Ширина 1 блок — створка ворот тоже одна. Дорожка ведёт от ворот до
     * южной клетки кольца вокруг костра, а от колонки ворот буквой Г уходит
     * к южному входу фермы: так маршрут «ворота → ферма» читается по земле,
     * а не угадывается.
     *
     * @param level  серверный уровень
     * @param plan   план
     * @param record лагерь (габариты слотов защищаются от дорожек)
     */
    private static void generatePaths(ServerLevel level, CampSitePlanner.Plan plan,
                                      CampRecord record) {
        int floorY = plan.getFloorY();
        int gateLocalX = plan.getGateLocalX();
        int gateLocalZ = plan.getGateLocalZ();
        int heartLocalZ = plan.getHeartPathLocalZ();

        // Дорожки описаны в локальной сетке и переносятся в мир тем же
        // поворотом, что и вся геометрия. Поэтому рисунок двора при любой
        // ориентации остаётся тем же относительно ворот.

        // 1. От ворот внутрь двора. Ширина 1 блок — створка ворот тоже одна,
        //    и дорожка в 2 блока упиралась бы в косяк. Под полотном калитки
        //    тропинка идёт так же, как по двору: ванильная дверь на 15/16 блока
        //    не стоит, поэтому поддержку под ней разрешает CampGateBlock.
        for (CampPathLayout.Cell cell : CampPathLayout.gateToHeart(gateLocalX, gateLocalZ, heartLocalZ)) {
            setPath(level, record, plan, cell.x(), cell.z(), floorY);
        }

        // 1б. Подход снаружи: три клетки шириной, иначе вход в одну створку
        //     читается как щель. Кладётся первым, чтобы не перекрыть двор.
        for (CampPathLayout.Cell cell : CampPathLayout.approachOutside(gateLocalX, gateLocalZ,
                APPROACH_LENGTH)) {
            if (plan.getShape().contains(cell.x(), cell.z())) {
                continue;
            }
            setPath(level, record, plan, cell.x(), cell.z(), floorY);
        }

        // 2. Ответвления к входам модулей: по колонке ворот до строки перед
        //    входом, затем по этой строке к оси модуля. Вход любого шаблона
        //    смотрит на юг, поэтому последняя клетка лежит снаружи габарита.
        //    Раньше так подводили только ферму, и склад, ангар и мастерская
        //    стояли без тропинки — к ним шли по траве.
        for (CampModuleGrid.ModuleCell module : plan.getModules()) {
            for (CampPathLayout.Cell cell : CampPathLayout.gateToModuleEntrance(gateLocalX,
                    module.centerX(), gateLocalZ, module.centerZ())) {
                setPath(level, record, plan, cell.x(), cell.z(), floorY);
            }
        }

        // 3. От костра к проулку палаток: без этой ветки палатки стояли в
        //    стороне от двора, и к ним не вело ничего, кроме травы.
        for (CampPathLayout.Cell cell : CampPathLayout.heartToTents(
                plan.getCampfireLocalX(), plan.getCampfireSouthLocalZ(),
                plan.getTentOriginX(), plan.getTentOriginZ())) {
            setPath(level, record, plan, cell.x(), cell.z(), floorY);
        }
    }

    /**
     * Заменить грунт тропинкой, не сломав уже стоящее строение.
     *
     * <p>{@code floorY} — первый воздушный ярус: игрок стоит ногами на нём,
     * а твёрдый грунт лежит на {@code floorY - 1}. Тропинка меняет именно
     * грунт, поэтому {@code dirt_path} ставится на {@code floorY - 1}:
     * блок на {@code floorY} поднял бы пол двора ступенькой в один блок.
     *
     * <p>Клетка пропускается, если над грунтом уже что-то стоит (стена,
     * модуль, дорожка другого шага): тропинки не должны проходить сквозь
     * постройки.
     *
     * <p>Клетки внутри габаритов слотов модулей пропускаются целиком: габарит
     * слота шире фактического модуля на запас, и дорожка не должна проходить
     * по территории постройки даже по её краю.
     *
     * <p>Отдельно запрещена замена {@code farmland}. У фермы нижний слой —
     * пашня с посевами: {@code wheat} стоит на {@code floorY} и блокирует
     * дорожку, но это защита «по факту культуры». Если культура в клетке
     * отсутствует (снята игроком, сломана пересчётом форм), проверка
     * {@code isAir} пропускает дорожку, и {@code dirt_path} встаёт вместо
     * пашни. Пашня под посевом — единственная опора культуры, поэтому такая
     * замена и давала выпадающие семена. Проверка по блоку грунта закрывает
     * это независимо от того, что стоит сверху.
     *
     * @param level  серверный уровень
     * @param record лагерь (для габаритов уже стоящих слотов)
     * @param plan   план (для перевода локальной клетки в мир)
     * @param localX локальная клетка по X
     * @param localZ локальная клетка по Z
     * @param floorY ярус пола двора (первый воздушный)
     */
    private static void setPath(ServerLevel level, CampRecord record, CampSitePlanner.Plan plan,
                                int localX, int localZ, int floorY) {
        BlockPos above = plan.localToWorld(localX, localZ, floorY);
        BlockState aboveState = level.getBlockState(above);
        // Полотно калитки стоит на ярусе пола, и под ним тоже нужна тропинка:
        // дверь — не постройка, а проход, её клетку дорожка не обходит.
        if (!aboveState.isAir() && !(aboveState.getBlock() instanceof DoorBlock)) {
            return;
        }
        if (insideModuleSlot(record, above)) {
            return;
        }
        // Палатка — один блок с пологом 3×3: дорожка не должна заползать ни
        // под неё, ни под её края, иначе палатка стоит прямо на тропинке.
        if (CampTents.underTent(level, above)) {
            return;
        }
        BlockPos ground = above.below();
        BlockState groundState = level.getBlockState(ground);
        if (groundState.is(Blocks.FARMLAND)) {
            return;
        }
        // Under a camp-gate leaf use the special path: vanilla dirt_path would
        // decay to dirt here on the next tick and drop the door with it.
        BlockState path = aboveState.getBlock() instanceof CampGateBlock
                ? ModBlocks.CAMP_GATE_PATH.get().defaultBlockState()
                : Blocks.DIRT_PATH.defaultBlockState();
        level.setBlock(ground, path, Block.UPDATE_CLIENTS);
    }

    /**
     * Точка внутри габарита уже поставленного слота модуля.
     *
     * @param record лагерь
     * @param pos    точка в мире
     * @return {@code true}, если точка в чьём-то слоте
     */
    private static boolean insideModuleSlot(CampRecord record, BlockPos pos) {
        for (CampModuleSlot slot : record.getModuleSlots().values()) {
            if (slot.getBounds().contains(pos)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Периметр компактного аванпоста.
     *
     * <p>Геометрия описана в локальных клетках {@code 0..side}, где
     * {@code side == 2*radius}. Клетки стены берутся из раскладки
     * {@link CampWallPlan} по обводу {@link CampShape}:
     * <ul>
     *     <li>опоры стоят по отрезкам обвода с пролётами 5–6 клеток;</li>
     *     <li>между опорами — панели на ярусах 0 и 1;</li>
     *     <li>квадрат вышки периметр пропускает: там стоят её собственные
     *     столбы и забор, стены вышки продолжают стены лагеря;</li>
     *     <li>южный центр — ворота шириной пять клеток: опоры проёма высотой 4
     *     (на блок выше стены), глухие панели по бокам и единственная створка
     *     посередине;</li>
     *     <li>ярус 2 — проволока по панелям и поверх опор (линия непрерывная);
     *     над проёмом — своя проволока на ярусе 3 поверх рамы.</li>
     * </ul>
     *
     * <p>Порядок обхода: сначала опоры, потом панели, потом проволока.
     * {@code SectionBlock.canSurvive} требует соседа вдоль оси или несущий блок
     * снизу, поэтому колонны опор должны стоять первыми — иначе панели и
     * проволока не найдут опоры и будут уничтожены.
     *
     * @param level серверный уровень
     * @param plan  план
     */
    private static void generatePerimeter(ServerLevel level, CampSitePlanner.Plan plan) {
        int floorY = plan.getFloorY();
        CampWallPlan wall = plan.getWall();

        // === 1. Опоры периметра и рама проёма ===
        // Опоры идут первыми: SectionBlock.canSurvive требует соседа вдоль оси
        // или несущий блок снизу, иначе секция рассыпается.
        for (int[] cell : wall.posts()) {
            placePostColumn(level, plan, cell[0], cell[1], floorY, 2);
        }
        placeGateFrame(level, plan, floorY);

        // === 2. Панели (ярусы 0 и 1) ===
        fillWallPanels(level, plan, floorY);

        // === 3. Проволока (ярус 2) ===
        fillWallWire(level, plan, floorY);

        // === 4. Створка ворот, перемычка и проволока над проёмом ===
        placeGate(level, plan, floorY);
    }

    /**
     * Наконечник на углах двора и на стойках проёма ворот.
     *
     * <p>Угол — единственное место, где проволока срезается: наконечник
     * занимает её клетку (ярус 2) вместо полотна, и соседние секции проволоки
     * замыкаются на оголовок торцами. Стойки проёма подняты на два блока выше
     * стены, поэтому оголовок встаёт на верхний блок столба ярусом 4. Опоры
     * внутри пролёта остаются с проволокой: наконечники через каждые пять
     * клеток спорили бы с полотном и читались бы частоколом.
     *
     * @param level  серверный уровень
     * @param plan   план
     * @param floorY ярус пола двора
     */
    private static void placePostTips(ServerLevel level, CampSitePlanner.Plan plan, int floorY) {
        CampWallPlan wall = plan.getWall();
        for (int[] cell : wall.posts()) {
            BlockPos pos = plan.localToWorld(cell[0], cell[1], floorY + 2);
            BlockState state = level.getBlockState(pos);
            if (state.getBlock() instanceof WireSectionBlock) {
                placePostTip(level, pos);
                continue;
            }
            // Опору подняли выше проволоки (столб или брус): оголовок встаёт
            // на её верх, полотно при этом не режется.
            BlockPos above = pos.above();
            if (state.getBlock() instanceof PostBlock && level.getBlockState(above).isAir()) {
                placePostTip(level, above);
            }
            // В клетке опоры уже стоит чужая постройка (вышка) — её не трогаем.
        }
        sealPostBases(level, plan, floorY);
    }

    /**
     * Подсыпать землю под опоры периметра.
     *
     * <p>Выравнивание площадки идёт по клеткам двора, а опоры стоят на клетках
     * обвода: на склоне там остаётся воздух, и опора висит над дырой — «пустой
     * блок, там нет земли». Подсыпка доходит до первой твёрдой клетки, но не
     * глубже трёх, чтобы не пробивать скалу под лагерем.
     *
     * @param level  серверный уровень
     * @param plan   план лагеря
     * @param floorY ярус пола
     */
    private static void sealPostBases(ServerLevel level, CampSitePlanner.Plan plan, int floorY) {
        // Подсыпка идёт по фактическим блокам, а не по клеткам плана: опора
        // может стоять на ярус выше пола (на склоне её подняли вместе с
        // рельефом) или прийти из шаблона постройки. Тогда сверка «клетка плана
        // на floorY занята PostBlock» её пропускала, и под опорой оставался
        // воздух — «пустой блок, там нет земли».
        int radius = plan.getRadius() + 2;
        BlockPos center = plan.getCenter();
        for (BlockPos pos : BlockPos.betweenClosed(center.getX() - radius, floorY - 1,
                center.getZ() - radius, center.getX() + radius, floorY + 2,
                center.getZ() + radius)) {
            BlockState state = level.getBlockState(pos);
            if (!(state.getBlock() instanceof PostBlock)
                    || state.getValue(PostBlock.AXIS) != Direction.Axis.Y) {
                continue;
            }
            fillPostBase(level, pos);
        }
    }

    /**
     * Подсыпать землю под одну вертикальную опору до первой твёрдой клетки.
     *
     * <p>Верхняя клетка подсыпки — дёрн: в просадочном столбце она остаётся
     * поверхностью двора и видна вокруг опоры, и голый {@code dirt} читался
     * как «блок земли» посреди газона. Глубже клетка не видна, там земля.
     */
    private static void fillPostBase(ServerLevel level, BlockPos post) {
        for (int depth = 1; depth <= POST_BASE_DEPTH; depth++) {
            BlockPos ground = post.below(depth);
            BlockState state = level.getBlockState(ground);
            if (!state.isAir() && !state.canBeReplaced()) {
                return;
            }
            Block top = depth == 1 ? Blocks.GRASS_BLOCK : Blocks.DIRT;
            level.setBlock(ground, top.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    /**
     * Поставить оголовок и пересчитать торцы проволоки вокруг него.
     *
     * @param level серверный уровень
     * @param pos   клетка, которую занимает оголовок
     */
    private static void placePostTip(ServerLevel level, BlockPos pos) {
        level.setBlock(pos, ModBlocks.POST_TIP.get().defaultBlockState(), Block.UPDATE_CLIENTS);
        closeWireEnds(level, pos);
    }

    /**
     * Пересчитать торцы проволоки вокруг клетки, забранной наконечником.
     *
     * <p>Установка с {@link Block#UPDATE_CLIENTS} соседей не будит, а полотно
     * проволоки рисует торец по отсутствию соседа вдоль оси. Без этого прохода
     * соседняя секция продолжала бы тянуться к пустой клетке угла.
     *
     * @param level серверный уровень
     * @param pos   клетка, занятая наконечником
     */
    private static void closeWireEnds(ServerLevel level, BlockPos pos) {
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos neighbour = pos.relative(direction);
            BlockState state = level.getBlockState(neighbour);
            if (!(state.getBlock() instanceof WireSectionBlock)) {
                continue;
            }
            BlockState updated = state.updateShape(direction.getOpposite(),
                    level.getBlockState(pos), level, neighbour, pos);
            if (!updated.equals(state)) {
                level.setBlock(neighbour, updated, Block.UPDATE_CLIENTS);
            }
        }
    }

    /** Ось клеток стены: северная и южная идут по X, западная и восточная — по Z. */
    private static Direction.Axis wallAxis(CampShape.Side side) {
        return side.runsAlongX() ? Direction.Axis.X : Direction.Axis.Z;
    }

    /**
     * Забор с колючкой между опорами вышки.
     *
     * <p>Клетки своей стены вышка забирает под себя, и общий цикл панелей
     * оставляет их пустыми: между её угловыми столбами зиял бы проём. Закрываем
     * три внутренние клетки теми же панелями и проволокой, что и соседние
     * пролёты, — стена идёт через вышку неразрывно.
     *
     * @param level  серверный уровень
     * @param plan   план
     * @param floorY ярус пола двора
     */
    private static void placeTowerFence(ServerLevel level, CampSitePlanner.Plan plan, int floorY) {
        CampWatchtowerLayout tower = plan.getWatchtowerLayout();
        Direction.Axis localAxis = wallAxis(tower.side());
        // Опоры-ноги вышки стоят по краям её пяти клеток: зашиваем три внутри.
        // Крайние клетки зашиваем только если шаблон оставил там пустоту —
        // ногу перекрывать нельзя, на ней держится второй ярус башни.
        for (int offset = -CampWatchtowerLayout.FOOTPRINT / 2;
             offset <= CampWatchtowerLayout.FOOTPRINT / 2; offset++) {
            int lx = tower.wallX(offset);
            int lz = tower.wallZ(offset);
            boolean leg = Math.abs(offset) == CampWatchtowerLayout.FOOTPRINT / 2
                    && isWallBlock(level.getBlockState(plan.localToWorld(lx, lz, floorY)));
            if (leg) {
                continue;
            }
            for (int y = 0; y < 2; y++) {
                fillSpan(level, plan, lx, lz, floorY + y, localAxis, y + lx * 3 + lz);
            }
            placeWire(level, plan.localToWorld(lx, lz, floorY + 2), plan.worldAxis(localAxis));
        }
        fenceTowerBodyOnOutline(level, plan, floorY);
    }

    /**
     * Дошить грани тела вышки, которые сами вышли на обвод двора.
     *
     * <p>Квадрат вышки стоит в углу двора и потому касается двух граней
     * обвода: внешний ряд {@code placeTowerFence} зашивает как пролёт, а
     * вторая грань — это грань тела, и её план забором не считал. Там, где
     * эта грань совпадает с обводом, между ногами вышки оставался проём
     * шириной в 2–3 клетки: снаружи видно сквозь весь угол, а линия стены
     * подходит к нему по диагонали. Зашиваем каждую клетку тела, у которой
     * сосед снаружи, панелями вдоль этой грани; лестница и вход смотрят
     * внутрь двора, поэтому их грань сюда не попадает.
     */
    private static void fenceTowerBodyOnOutline(ServerLevel level, CampSitePlanner.Plan plan,
                                                int floorY) {
        CampWatchtowerLayout tower = plan.getWatchtowerLayout();
        CampShape shape = plan.getShape();
        int half = CampWatchtowerLayout.FOOTPRINT / 2;
        for (int dz = -half; dz <= half; dz++) {
            for (int dx = -half; dx <= half; dx++) {
                int lx = tower.centerX() + dx;
                int lz = tower.centerZ() + dz;
                if (!shape.isBoundary(lx, lz)) {
                    continue;
                }
                Direction.Axis localAxis = outlineAxis(shape, lx, lz);
                if (localAxis == null) {
                    continue;
                }
                BlockPos floor = plan.localToWorld(lx, lz, floorY);
                if (!level.getBlockState(floor).isAir()
                        || !level.getBlockState(floor.above()).isAir()) {
                    continue;
                }
                for (int y = 0; y < 2; y++) {
                    fillSpan(level, plan, lx, lz, floorY + y, localAxis, y + lx * 3 + lz);
                }
                placeWire(level, plan.localToWorld(lx, lz, floorY + 2), plan.worldAxis(localAxis));
            }
        }
    }

    /** Ось полотна по клетке обвода: по X, если двор кончается с севера или юга. */
    private static Direction.Axis outlineAxis(CampShape shape, int lx, int lz) {
        boolean horizontal = !shape.contains(lx, lz - 1) || !shape.contains(lx, lz + 1);
        boolean vertical = !shape.contains(lx - 1, lz) || !shape.contains(lx + 1, lz);
        if (horizontal && !vertical) {
            return Direction.Axis.X;
        }
        if (vertical && !horizontal) {
            return Direction.Axis.Z;
        }
        return null;
    }

    /** Блок забора: опора, панель или проволока. */
    private static boolean isWallBlock(BlockState state) {
        return state.getBlock() instanceof SectionBlock || state.getBlock() instanceof PostBlock;
    }

    /**
     * Закрыть зазоры в линии забора.
     *
     * <p>План считает стену непрерывной, но после него по площадке проходят
     * шаблоны построек: вышка приносит на линию стены воздух, модуль встаёт
     * вплотную, рельеф поднимается выше двора. Проход идёт последним и
     * добивает в клетках стены панель или опору, если там осталась пустота, —
     * тогда забор не рвётся дырой с висящей над ней проволокой.
     *
     * @param level  серверный уровень
     * @param plan   план
     * @param floorY ярус пола двора
     */
    private static void sealWall(ServerLevel level, CampSitePlanner.Plan plan, int floorY) {
        CampWallPlan wall = plan.getWall();
        for (int[] cell : wall.posts()) {
            sealWallCell(level, plan, wall, cell[0], cell[1], floorY);
        }
        for (int[] cell : wall.panels()) {
            sealWallCell(level, plan, wall, cell[0], cell[1], floorY);
        }
        for (int[] cell : wall.wires()) {
            CampShape.Side side = wall.sideOf(cell[0], cell[1]);
            if (side == null && plan.getWatchtowerLayout() != null) {
                side = plan.getWatchtowerLayout().side();
            }
            if (side == null) {
                continue;
            }
            BlockPos wire = plan.localToWorld(cell[0], cell[1], floorY + 2);
            // Без панели под проволокой она висит в воздухе; такие клетки
            // зашивает sealOutline вместе с осью стены.
            if (!isWallBlock(level.getBlockState(plan.localToWorld(cell[0], cell[1], floorY)))) {
                continue;
            }
            if (!isWallBlock(level.getBlockState(wire))) {
                placeWire(level, wire, plan.worldAxis(wallAxis(side)));
            }
        }
    }

    /**
     * Зашить обвод двора целиком, а не только клетки плана.
     *
     * <p>План держит стену списком опор и панелей, и клетка, которой в этом
     * списке нет вовсе, остаётся пустой: её занял шаблон постройки, её съел
     * обрезанный ряд у вышки, или рельеф поднялся выше двора. Такой разрыв
     * виден как дыра в линии забора, а над ней висит проволока. Проход идёт
     * последним, смотрит на каждую клетку обвода и заполняет пустую: панель
     * вдоль стены, опору там, где вдоль стены забора рядом нет. Ось панели берётся
     * из стороны отрезка, а не из соседей: у вышки соседи стоят поперёк стены.
     * Проволока ставится вторым проходом только над зашитой линией.
     */
    private static void sealOutline(ServerLevel level, CampSitePlanner.Plan plan, int floorY) {
        Set<Long> gateCells = gateCells(plan);
        Set<Long> seen = new HashSet<>();
        for (CampShape.Segment segment : plan.getShape().segments()) {
            Direction.Axis axis = wallAxis(segment.side());
            List<int[]> line = new ArrayList<>();
            for (int i = 0; i < segment.length(); i++) {
                int lx = segment.xAt(i);
                int lz = segment.zAt(i);
                if (gateCells.contains(cellKey(lx, lz)) || !seen.add(cellKey(lx, lz))) {
                    continue;
                }
                line.add(new int[]{lx, lz});
            }
            for (int[] cell : line) {
                sealOutlineCell(level, plan, cell[0], cell[1], floorY, axis);
            }
            sealOutlineWire(level, plan, line, floorY, axis);
        }
    }

    private static long cellKey(int lx, int lz) {
        return ((long) lx << 32) ^ (lz & 0xffffffffL);
    }

    private static void sealOutlineCell(ServerLevel level, CampSitePlanner.Plan plan,
                                        int lx, int lz, int floorY, Direction.Axis axis) {
        if (!level.getBlockState(plan.localToWorld(lx, lz, floorY)).isAir()) {
            return;
        }
        // Ось панели задаёт сама стена: соседи бывают перпендикулярны ей
        // (панели боковой грани вышки), и по ним панель встала бы поперёк.
        if (!fenceAlong(level, plan, lx, lz, floorY, axis, -1)
                && !fenceAlong(level, plan, lx, lz, floorY, axis, 1)) {
            placePostColumn(level, plan, lx, lz, floorY, 2);
            return;
        }
        for (int y = 0; y < 2; y++) {
            BlockPos pos = plan.localToWorld(lx, lz, floorY + y);
            if (level.getBlockState(pos).isAir()) {
                fillSpan(level, plan, lx, lz, floorY + y, axis, y + lx * 3 + lz);
            }
        }
    }

    /** Проволока по зашитой линии: клетки, у которых есть сосед по той же оси. */
    private static void sealOutlineWire(ServerLevel level, CampSitePlanner.Plan plan,
                                        List<int[]> line, int floorY, Direction.Axis axis) {
        boolean[] wall = new boolean[line.size()];
        for (int i = 0; i < line.size(); i++) {
            int[] cell = line.get(i);
            wall[i] = isWallBlock(level.getBlockState(
                    plan.localToWorld(cell[0], cell[1], floorY)));
        }
        for (int i = 0; i < line.size(); i++) {
            if (!wall[i]) {
                continue;
            }
            int[] cell = line.get(i);
            BlockPos wire = plan.localToWorld(cell[0], cell[1], floorY + 2);
            if (!level.getBlockState(wire).isAir()) {
                continue;
            }
            // Проволока держится только за соседнюю по той же оси.
            boolean neighbour = false;
            for (int step = -1; step <= 1 && !neighbour; step += 2) {
                int j = i + step;
                if (j < 0 || j >= line.size() || !wall[j]) {
                    continue;
                }
                BlockState state = level.getBlockState(
                        plan.localToWorld(line.get(j)[0], line.get(j)[1], floorY + 2));
                neighbour = state.isAir() || state.getBlock() instanceof SectionBlock;
            }
            if (neighbour) {
                placeWire(level, wire, plan.worldAxis(axis));
            }
        }
    }

    /** Забор стоит у клетки вдоль оси стены на шаге {@code step}. */
    private static boolean fenceAlong(ServerLevel level, CampSitePlanner.Plan plan,
                                      int lx, int lz, int floorY, Direction.Axis axis, int step) {
        int nx = lx + (axis == Direction.Axis.X ? step : 0);
        int nz = lz + (axis == Direction.Axis.Z ? step : 0);
        return isWallBlock(level.getBlockState(plan.localToWorld(nx, nz, floorY)));
    }

    /**
     * Ось линии, по которой клетка зажата забором с двух сторон.
     *
     * @return ось линии или {@code null}, если клетка не в линии забора
     */
    private static Direction.Axis slotAxis(ServerLevel level, CampSitePlanner.Plan plan,
                                           int lx, int lz, int floorY) {
        for (Direction.Axis axis : new Direction.Axis[]{Direction.Axis.X, Direction.Axis.Z}) {
            if (fenceAlong(level, plan, lx, lz, floorY, axis, -1)
                    && fenceAlong(level, plan, lx, lz, floorY, axis, 1)) {
                return axis;
            }
        }
        return null;
    }

    /**
     * Довести линию забора до грани основания вышки.
     *
     * <p>Вышка стоит в кармане у ступени обвода, и её открытая грань встаёт
     * вровень с линией забора: стена обвода кончается на углу, дальше идут
     * только ноги вышки, а между ними остаётся клетка воздуха. Снаружи сквозь
     * неё видно двор, а проволока над ней висит без полотна. Проход идёт после
     * {@code sealOutline}: если ряд или столбец грани вышки несёт клетки обвода
     * за пределами её собственной стены, линия продолжается — воздух между
     * ногами зашивается панелью на двух ярусах, сверху ложится проволока.
     */
    private static void sealOpenSlots(ServerLevel level, CampSitePlanner.Plan plan, int floorY) {
        CampWatchtowerLayout tower = plan.getWatchtowerLayout();
        if (tower == null) {
            return;
        }
        CampShape shape = plan.getShape();
        Set<Long> gateCells = gateCells(plan);
        int half = CampWatchtowerLayout.FOOTPRINT / 2;
        for (int lz = tower.centerZ() - half; lz <= tower.centerZ() + half; lz++) {
            for (int lx = tower.centerX() - half; lx <= tower.centerX() + half; lx++) {
                if (gateCells.contains(cellKey(lx, lz))
                        || !level.getBlockState(plan.localToWorld(lx, lz, floorY)).isAir()) {
                    continue;
                }
                Direction.Axis axis = slotAxis(level, plan, lx, lz, floorY);
                if (axis == null || !lineRunsInto(shape, tower, lx, lz, axis)) {
                    continue;
                }
                for (int y = 0; y < 2; y++) {
                    BlockPos pos = plan.localToWorld(lx, lz, floorY + y);
                    if (level.getBlockState(pos).isAir()) {
                        fillSpan(level, plan, lx, lz, floorY + y, axis, y + lx * 3 + lz);
                    }
                }
                BlockPos wire = plan.localToWorld(lx, lz, floorY + 2);
                if (level.getBlockState(wire).isAir()) {
                    placeWire(level, wire, plan.worldAxis(axis));
                }
            }
        }
    }

    /**
     * Линия обвода идёт по ряду клетки снаружи стены самой вышки.
     *
     * <p>Грань, за которой начинается забор, — продолжение стены двора; грань,
     * где обвод есть только у стены самой вышки, остаётся открытой, иначе
     * вокруг основания встаёт второй забор.
     */
    private static boolean lineRunsInto(CampShape shape, CampWatchtowerLayout tower,
                                        int lx, int lz, Direction.Axis axis) {
        int half = CampWatchtowerLayout.FOOTPRINT / 2;
        int from = axis == Direction.Axis.X ? tower.centerX() - half : tower.centerZ() - half;
        int to = axis == Direction.Axis.X ? tower.centerX() + half : tower.centerZ() + half;
        for (int i = from; i <= to; i++) {
            int x = axis == Direction.Axis.X ? i : lx;
            int z = axis == Direction.Axis.X ? lz : i;
            if (shape.isBoundary(x, z) && !tower.onWallCell(x, z)) {
                return true;
            }
        }
        return false;
    }

    private static void sealWallCell(ServerLevel level, CampSitePlanner.Plan plan,
                                     CampWallPlan wall, int lx, int lz, int floorY) {
        CampShape.Side side = wall.sideOf(lx, lz);
        if (side == null) {
            return;
        }
        if (wall.isPost(lx, lz)) {
            BlockPos pos = plan.localToWorld(lx, lz, floorY);
            if (!isWallBlock(level.getBlockState(pos))) {
                placePostColumn(level, plan, lx, lz, floorY, 2);
            }
            return;
        }
        for (int y = 0; y < 2; y++) {
            BlockPos pos = plan.localToWorld(lx, lz, floorY + y);
            if (isWallBlock(level.getBlockState(pos))) {
                continue;
            }
            fillSpan(level, plan, lx, lz, floorY + y, wallAxis(side), y + lx * 3 + lz);
        }
    }

    /**
     * Развернуть лестницу вышки лицом к костру.
     *
     * <p>Шаблон поворачивается вместе с лагерем, и лицо лестницы уезжало вслед
     * за поворотом: на одной стороне площадки на неё смотрят со двора, на
     * другой — в стену вышки. Лицо считается по миру, от клетки лестницы к
     * центру двора, поэтому подниматься на вышку всегда удобно со стороны
     * костра.
     *
     * @param level серверный уровень
     * @param plan  план
     */
    private static void faceTowerLadderToCenter(ServerLevel level, CampSitePlanner.Plan plan) {
        BlockPos center = plan.getCenter();
        BlockPos tower = plan.getWatchtowerPos();
        int half = CampWatchtowerLayout.FOOTPRINT / 2;
        for (int dx = -half; dx <= half; dx++) {
            for (int dz = -half; dz <= half; dz++) {
                // Лестница в шаблоне занимает четыре нижних блока.
                for (int y = 0; y < 4; y++) {
                    BlockPos pos = new BlockPos(tower.getX() + dx, tower.getY() + y, tower.getZ() + dz);
                    BlockState state = level.getBlockState(pos);
                    if (!state.is(ModBlocks.PLANK_LADDER.get())) {
                        continue;
                    }
                    int toX = center.getX() - pos.getX();
                    int toZ = center.getZ() - pos.getZ();
                    Direction facing = Math.abs(toX) >= Math.abs(toZ)
                            ? (toX >= 0 ? Direction.EAST : Direction.WEST)
                            : (toZ >= 0 ? Direction.SOUTH : Direction.NORTH);
                    // UPDATE_CLIENTS: лестница висит без опоры, соседские
                    // обновления ей не нужны и только могли бы её снять.
                    level.setBlock(pos, state.setValue(LadderBlock.FACING, facing),
                            Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    /**
     * Рама проёма: поднятые опоры и глухие панели по бокам створки.
     *
     * <p>Опоры проёма выше стены на два блока (ярусы 0..3) и несут проволоку,
     * идущую над воротами поверх панелей; нижние два яруса уже поставлены
     * общим циклом опор. Клетки между ними обшиты до яруса 2, иначе проём
     * между опорами читается как дыра, а не как ворота.
     *
     * @param level  серверный уровень
     * @param plan   план
     * @param floorY ярус пола двора
     */
    private static void placeGateFrame(ServerLevel level, CampSitePlanner.Plan plan, int floorY) {
        CampWallPlan.Gate gate = plan.getWall().gate();
        if (gate == null) {
            return;
        }
        CampShape.Segment segment = gate.segment();
        Direction.Axis localAxis = wallAxis(segment.side());
        for (int i : new int[] {gate.from(), gate.to()}) {
            placePost(level, plan.localToWorld(segment.xAt(i), segment.zAt(i), floorY + 2));
            // Четвёртый ярус стойки — наконечник, а не опора: колючка над
            // проёмом идёт по нему, поэтому полотно должно кончаться на нём,
            // а не на опоре под ним.
            placePostTip(level, plan.localToWorld(segment.xAt(i), segment.zAt(i), floorY + 3));
        }
        for (int i = gate.from() + 1; i < gate.to(); i++) {
            if (i == gate.center()) {
                continue;
            }
            for (int y = 0; y <= 2; y++) {
                placeMesh(level, plan.localToWorld(segment.xAt(i), segment.zAt(i), floorY + y),
                        plan.worldAxis(localAxis), y + i);
            }
        }
    }

    /**
     * Шаг 2: панели стен на двух нижних ярусах.
     *
     * @param level  серверный уровень
     * @param plan   план
     * @param floorY ярус пола двора
     */
    private static void fillWallPanels(ServerLevel level, CampSitePlanner.Plan plan, int floorY) {
        CampWallPlan wall = plan.getWall();
        for (int y = 0; y < 2; y++) {
            for (int[] cell : wall.panels()) {
                fillSpan(level, plan, cell[0], cell[1], floorY + y,
                        wallAxis(wall.sideOf(cell[0], cell[1])), y);
            }
        }
    }

    /**
     * Дёрн под верстаками TaCZ.
     *
     * <p>Шаблон мастерской кладёт под рабочие станции камень: у себя автор
     * строил их на земле, а в лагере пол модуля каменный. Проход ищет блоки
     * {@code tacz:gun_smith_table} и {@code tacz:ammo_workbench} в габаритах
     * модулей и меняет блок под ними на траву. Если TaCZ не установлен,
     * сравнение с чужим id просто ничего не находит.
     *
     * @param level серверный уровень
     * @param plan  план застройки
     */
    private static void grassUnderWorkbenches(ServerLevel level, CampSitePlanner.Plan plan) {
        int floorY = plan.getFloorY();
        for (CampModuleGrid.ModuleCell module : plan.getModules()) {
            for (int dx = 0; dx < CampModuleGrid.MODULE_WIDTH; dx++) {
                for (int dz = 0; dz < CampModuleGrid.MODULE_WIDTH; dz++) {
                    for (int dy = 0; dy <= 3; dy++) {
                        BlockPos pos = plan.localToWorld(module.x() + dx, module.z() + dz,
                                floorY + dy);
                        BlockState state = level.getBlockState(pos);
                        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
                        if (!"tacz".equals(id.getNamespace())
                                || !TACZ_WORKBENCHES.contains(id.getPath())) {
                            continue;
                        }
                        BlockPos ground = pos.below();
                        if (!level.getBlockState(ground).is(Blocks.GRASS_BLOCK)) {
                            level.setBlock(ground, Blocks.GRASS_BLOCK.defaultBlockState(),
                                    Block.UPDATE_CLIENTS);
                        }
                    }
                }
            }
        }
    }

    /**
     * Шаг 3: проволока на ярусе 2 — поверх панелей и над опорами.
     *
     * <p>Линия непрерывная: проволока накрывает и столб (столб занимает ярусы
     * 0 и 1), поэтому забор читается единой стеной, а не рядом пролётов.
     *
     * <p>Клетки ворот пропущены раскладкой: опоры проёма подняты до яруса 3, и
     * проволока заменила бы их верхний блок, а над проёмом лежит своя проволока
     * на ярусе 3 — здесь она была бы внутри панелей.
     *
     * @param level  серверный уровень
     * @param plan   план
     * @param floorY ярус пола двора
     */
    private static void fillWallWire(ServerLevel level, CampSitePlanner.Plan plan, int floorY) {
        CampWallPlan wall = plan.getWall();
        int wireY = floorY + 2;
        for (int[] cell : wall.wires()) {
            placeWire(level, plan.localToWorld(cell[0], cell[1], wireY),
                    plan.worldAxis(wallAxis(wall.sideOf(cell[0], cell[1]))));
        }
    }

    /**
     * Шаг 4: створка ворот, перемычка над ней и проволока проёма.
     *
     * @param level  серверный уровень
     * @param plan   план
     * @param floorY ярус пола двора
     */
    private static void placeGate(ServerLevel level, CampSitePlanner.Plan plan, int floorY) {
        CampWallPlan.Gate gate = plan.getWall().gate();
        if (gate == null) {
            return;
        }
        // Порог под створкой — тропинка, а не камень: дорожка двора не должна
        // обрываться у ворот. Кладётся до створки, иначе дверь уже стоит на
        // неподходящем блоке и сломалась бы при проверке опоры.
        level.setBlock(plan.getGatePos().below(), ModBlocks.CAMP_GATE_PATH.get().defaultBlockState(),
                Block.UPDATE_ALL);
        // Одна створка ровно в центре пролёта. Соседние клетки держат сетку
        // рамы на трёх ярусах, поставленную placeGateFrame раньше панелей.
        placeGateLeaf(level, plan.getGatePos(), plan.getGateFacing(), DoorHingeSide.LEFT);

        // Перемычка над створкой — строго на ярусе 2.
        //
        // Створка {@code DoorBlock} занимает ДВА блока: нижнюю половину на
        // {@code floorY} и верхнюю на {@code floorY + 1}. Поэтому {@code above()}
        // (один ярус вверх) попадает ровно в верхнюю половину двери и заменяет
        // её панелью — дверь остаётся без верха, ломается и рассыпается.
        // Перемычка ставится через {@code above(2)}, на первый свободный ярус.
        placeMesh(level, plan.getGatePos().above(2), plan.getGateWallAxis(), 1);

        // Проволока над проёмом на ярусе 3: идёт над перемычкой и глухими
        // панелями и замыкается на опоры проёма, поднятые до яруса 3 — их
        // верхние блоки стоят на том же ярусе, поэтому линия замкнута.
        // Сами клетки опор проволокой не закрываются.
        CampShape.Segment segment = gate.segment();
        Direction.Axis localAxis = wallAxis(segment.side());
        for (int i = gate.from() + 1; i < gate.to(); i++) {
            placeWire(level, plan.localToWorld(segment.xAt(i), segment.zAt(i), floorY + 3),
                    plan.worldAxis(localAxis));
        }
    }

    /**
     * Колонна опор в одной клетке периметра.
     *
     * <p>Опоры ставятся снизу вверх: {@code PostBlock.canSurvive} допускает
     * опору на опоре, но не на секции, поэтому нижняя должна уже стоять.
     *
     * @param level  серверный уровень
     * @param plan   план
     * @param lx     локальная клетка по X
     * @param lz     локальная клетка по Z
     * @param floorY ярус пола двора
     * @param height сколько блоков опоры
     */
    private static void placePostColumn(ServerLevel level, CampSitePlanner.Plan plan,
                                        int lx, int lz, int floorY, int height) {
        for (int i = 0; i < height; i++) {
            placePost(level, plan.localToWorld(lx, lz, floorY + i));
        }
    }

    /**
     * Заполнить пролёт между опорами панелью.
     *
     * <p>Материал детерминированно чередуется: примерно каждая четвёртая
     * панель — ржавая. Смещение берётся из координаты и яруса, поэтому
     * перегенерация того же лагеря даёт тот же рисунок.
     *
     * @param level серверный уровень
     * @param plan  план
     * @param lx    локальная клетка по X
     * @param lz    локальная клетка по Z
     * @param y     ярус в мире
     * @param localAxis ось пролёта в локальной сетке
     * @param tier  ярус панели (0 или 1)
     */
    private static void fillSpan(ServerLevel level, CampSitePlanner.Plan plan, int lx, int lz,
                                 int y, Direction.Axis localAxis, int tier) {
        placeSheet(level, plan.localToWorld(lx, lz, y), plan.worldAxis(localAxis),
                tier + lx * 3 + lz * 7);
    }

    /** Поставить панель листа с детерминированным выбором ржавого варианта. */
    private static void placeSheet(ServerLevel level, BlockPos pos, Direction.Axis axis, int seed) {
        int variant = Math.floorMod(seed, 5);
        Block block;
        if (variant == 1) {
            block = ModBlocks.RUSTED_SHEET_0.get();
        } else if (variant == 3) {
            block = ModBlocks.RUSTED_SHEET_1.get();
        } else {
            block = ModBlocks.SHEET_SECTION.get();
        }
        BlockState state = block.defaultBlockState().setValue(SectionBlock.AXIS, axis);
        level.setBlock(pos, state, Block.UPDATE_CLIENTS);
    }

    /** Поставить панель сетки с детерминированным выбором ржавого варианта. */
    private static void placeMesh(ServerLevel level, BlockPos pos, Direction.Axis axis, int seed) {
        int variant = Math.floorMod(seed, 5);
        Block block;
        if (variant == 1) {
            block = ModBlocks.RUSTED_MESH_0.get();
        } else if (variant == 3) {
            block = ModBlocks.RUSTED_MESH_1.get();
        } else {
            block = ModBlocks.MESH_SECTION.get();
        }
        BlockState state = block.defaultBlockState().setValue(SectionBlock.AXIS, axis);
        level.setBlock(pos, state, Block.UPDATE_CLIENTS);
    }

    /** Поставить панель проволоки с детерминированным выбором ржавого варианта. */
    private static void placeWire(ServerLevel level, BlockPos pos, Direction.Axis axis) {
        int variant = Math.floorMod(pos.getX() * 3 + pos.getZ() * 5, 5);
        Block block;
        if (variant == 1) {
            block = ModBlocks.RUSTED_WIRE_0.get();
        } else if (variant == 3) {
            block = ModBlocks.RUSTED_WIRE_1.get();
        } else {
            block = ModBlocks.WIRE_SECTION.get();
        }
        BlockState state = block.defaultBlockState().setValue(SectionBlock.AXIS, axis);
        level.setBlock(pos, state, Block.UPDATE_CLIENTS);
    }

    /**
     * Поставить калитку из сетки в проёме ворот.
     *
     * <p>Дверь смотрит на юг ({@code FACING = SOUTH}): она закрывает проём,
     * а игрок снаружи видит её лицевую сторону. Петля слева — створка
     * распахивается наружу, не уходя в толщу стены.
     *
     * <p>Полотно — сетка мода, поэтому сквозь закрытую калитку видно двор.
     *
     * @param level серверный уровень
     * @param pos   нижняя половина створки
     * @param hinge сторона петли
     */
    private static void placeGateLeaf(ServerLevel level, BlockPos pos, Direction facing,
                                      DoorHingeSide hinge) {
        BlockState lower = ModBlocks.MESH_GATE.get().defaultBlockState()
                .setValue(DoorBlock.FACING, facing)
                .setValue(DoorBlock.HINGE, hinge)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER);
        level.setBlock(pos, lower, Block.UPDATE_CLIENTS);
        level.setBlock(pos.above(),
                lower.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), Block.UPDATE_CLIENTS);
    }

    /**
     * Слоты вышки и фермы по плану.
     *
     * <p>Высота вставки различается по строению нижнего слоя модуля. У фермы
     * {@code y=0} — заменитель грунта (трава, пашня, тропинка): она встаёт на
     * {@code floorY - 1}, и её земля ложится вровень с двором. У вышки
     * {@code y=0} — уже пол постройки (oak_planks): она встаёт прямо на
     * {@code floorY}, иначе пол вышки утопал на блок ниже земли двора.
     *
     * @param level  серверный уровень
     * @param plan   план
     * @param record лагерь
     */
    private static void placeDefaultModules(ServerLevel level, CampSitePlanner.Plan plan,
                                            CampRecord record) {
        CampSavedData data = CampManager.data(level);

        CampStructurePlacer.placeModule(level, data, record, WATCHTOWER_SLOT, WATCHTOWER_ID,
                0, plan.getWatchtowerPos(), plan.getWatchtowerRotation());
        // Комнаты первыми: пара ферма-склад пристраивается к крайней комнате
        // через общую опору и перекрывает её колонку своими стенами.
        placeWorkshops(level, data, record, plan);
        // Склад-ангар пристраивается к мастерской с другой стороны, чем пара
        // «склад + ферма»: он тоже делит с ней общую опору.
        placeWarehouse(level, data, record, plan);
        // Ферма первой, склад второй: у склада общая с фермой опора несёт полку
        // и край навеса, а в шаблоне фермы в этой колонке воздух. Обратный
        // порядок стёр бы полку и вырезал бы угол крыши склада.
        placeFarm(level, data, record, plan);
        placeStorage(level, data, record, plan);
        placeFarmDressing(level, plan);
        CampTents.place(level, plan, record);
    }

    /**
     * Компостница у опоры фермы и фонарь на опоре.
     *
     * <p>Опоры шаблона ищутся по миру, а не по номерам клеток: так поворот
     * модуля не приходится учитывать второй раз, а при смене шаблона фермы
     * украшения просто переедут на новые опоры.
     */
    private static void placeFarmDressing(ServerLevel level, CampSitePlanner.Plan plan) {
        var templateOpt = level.getStructureManager().get(FARM_LVL1_ID);
        if (templateOpt.isEmpty()) {
            return;
        }
        StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(plan.getFarmRotation());
        var probe = templateOpt.get().getBoundingBox(settings, BlockPos.ZERO);
        CampModuleFootprint.Bounds bounds = CampModuleFootprint.centered(plan.getFarmPos().getX(),
                plan.getFarmPos().getZ(), probe.maxX() - probe.minX(), probe.maxZ() - probe.minZ());

        BlockPos lanternSpot = null;
        boolean composterPlaced = false;
        int baseY = plan.getFarmPos().getY();
        Set<Long> entrance = farmEntranceCells(plan);
        for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                for (int y = baseY; y <= baseY + 4; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!level.getBlockState(pos).is(ModBlocks.POST.get())) {
                        continue;
                    }
                    BlockPos above = pos.above();
                    if (!level.getBlockState(above).isAir()) {
                        continue;
                    }
                    if (lanternSpot == null) {
                        lanternSpot = above;
                    } else if (!composterPlaced) {
                        composterPlaced = placeComposter(level, pos, entrance);
                    }
                }
            }
        }
        if (lanternSpot != null) {
            level.setBlock(lanternSpot, Blocks.LANTERN.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    /**
     * Клетки дорожки к входу фермы (XZ-ключи): компостница не должна их занимать.
     *
     * <p>Дорожка к модулю входит в него по ряду {@link CampPathLayout#FARM_ENTRANCE_OFFSET}
     * южнее центра. Компостница в такой клетке перекрывает проход, и проход
     * к ферме остаётся с дырой в полотне — так и вышло в серии.
     */
    private static Set<Long> farmEntranceCells(CampSitePlanner.Plan plan) {
        Set<Long> cells = new HashSet<>();
        int row = plan.getFarmLocalZ() + CampPathLayout.FARM_ENTRANCE_OFFSET;
        for (int lx = plan.getFarmLocalX() - 4; lx <= plan.getFarmLocalX() + 4; lx++) {
            BlockPos cell = plan.localToWorld(lx, row, plan.getFarmPos().getY());
            cells.add(packXZ(cell));
        }
        return cells;
    }

    private static long packXZ(BlockPos pos) {
        return ((long) pos.getX() << 32) ^ (pos.getZ() & 0xFFFFFFFFL);
    }

    /** Компостница в свободной клетке рядом с опорой; {@code false}, если места нет. */
    private static boolean placeComposter(ServerLevel level, BlockPos post, Set<Long> entrance) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos spot = post.relative(side);
            if (entrance.contains(packXZ(spot))) {
                continue;
            }
            if (!level.getBlockState(spot).isAir()) {
                continue;
            }
            BlockPos under = spot.below();
            if (!level.getBlockState(under).isFaceSturdy(level, under, Direction.UP)) {
                continue;
            }
            level.setBlock(spot, Blocks.COMPOSTER.defaultBlockState(), Block.UPDATE_ALL);
            return true;
        }
        return false;
    }

    /**
     * Поставить комнаты мастерской.
     *
     * <p>Каждая комната получает один шаблон 5×5 с мастерской: навес, фонарь и
     * верстаки TaCZ. Вход шаблона (дорожка {@code dirt_path}) на севере, поэтому
     * поворот берётся из плана — с доворотом на 180°, чтобы вход смотрел во двор,
     * а верстаки стояли у дощатой задней стенки. Соседние комнаты стыкуются
     * через общую опору: шаблон не несёт стен, поэтому стык остаётся открытым.
     *
     * <p>Своё {@code facing} TaCZ вместе со структурой не поворачивает, а половины
     * стола оружия связывает по {@code part=head/foot} вдоль {@code facing}.
     * Поэтому мебель TaCZ из шаблона не берётся вовсе: и пара, и верстак для
     * патронов ставятся заново по формулам от габарита модуля в
     * {@link CampStructurePlacer}, а всё, что шаблон положил в их клетки,
     * снимается. Значения в самом {@code workshop_lvl1.nbt}
     * ({@code workbench_a facing=north}, стол {@code facing=east}) — авторский
     * фронт на север, к работе они отношения не имеют.
     *
     * @param level  серверный уровень
     * @param data   хранилище
     * @param record лагерь
     * @param plan   план застройки
     */
    private static void placeWorkshops(ServerLevel level, CampSavedData data, CampRecord record,
                                       CampSitePlanner.Plan plan) {
        int index = 0;
        // Мебель шаблона прижата к правой стене комнаты, её смещение от центра
        // WAREHOUSE_FURNITURE_DX зеркалит. Зеркало считаем по клетке самой
        // комнаты: угловая мастерская ставит комнаты вдоль разных стен, и одно
        // зеркало на всех (по layout.westSide) уводило мебель правой комнаты от
        // её внешней стены — верстак вставал спиной к лагерю.
        for (CampWorkshopLayout.Placement placement
                : CampWorkshopLayout.placements(workshopRooms(plan))) {
            BlockPos base = plan.localToWorld(placement.x(), placement.z(), plan.getFloorY() - 1);
            Mirror mirror = mirrorToOuterWall(plan, base, plan.getWorkshopRotation(),
                    WORKSHOP_FURNITURE_DX);
            fillModuleBase(level, base, WORKSHOP_ID, plan.getWorkshopRotation());
            CampStructurePlacer.placeModule(level, data, record,
                    WORKSHOP_SLOT_PREFIX + index++, WORKSHOP_ID, 0, base,
                    plan.getWorkshopRotation(), mirror);
        }
    }

    /** Смещение мебели мастерской по X шаблона: верстаки стоят в столбцах 2-3. */
    private static final int WORKSHOP_FURNITURE_DX = 1;

    private static List<CampModuleGrid.ModuleCell> workshopRooms(CampSitePlanner.Plan plan) {
        return plan.getModules().stream()
                .filter(room -> room.module().kind() == CampModuleGrid.Kind.WORKSHOP)
                .toList();
    }

    /**
     * Поставить склад — парную к ферме постройку.
     *
     * <p>Склад берётся из готового шаблона {@code storage_lvl1}: это боковая
     * секция фермы с бочками, верстаком и полками. В раскладке он стоит
     * вплотную к ферме и делит с ней опоры, так что пара читается как один
     * комплекс. Вход шаблона на южной стороне, поэтому поворот берётся
     * из плана: только от планировки, без доворота на 180°, как у фермы.
     *
     * @param level  серверный уровень
     * @param data   хранилище
     * @param record лагерь
     * @param plan   план застройки
     */
    private static void placeStorage(ServerLevel level, CampSavedData data, CampRecord record,
                                     CampSitePlanner.Plan plan) {
        // Как и у фермы, {@code y=0} шаблона — слой земли на уровне двора.
        BlockPos base = plan.getStoragePos();

        fillModuleBase(level, base, STORAGE_ID, plan.getStorageRotation());

        CampStructurePlacer.placeModule(level, data, record, STORAGE_SLOT, STORAGE_ID,
                0, base, plan.getStorageRotation());
    }

    /**
     * Разместить склад-ангар у мастерской.
     *
     * <p>Шаблон {@code warehouse_lvl1} — угловая заготовка, вырезанная до 5×5:
     * бочки, печь, верстак и патронный ящик у южной стены, открытая сторона
     * к двору. Ставится на ярус {@code floorY - 1}, как и прочие модули.
     *
     * @param level  серверный уровень
     * @param data   хранилище
     * @param record лагерь
     * @param plan   план
     */
    private static void placeWarehouse(ServerLevel level, CampSavedData data, CampRecord record,
                                      CampSitePlanner.Plan plan) {
        BlockPos base = plan.getWarehousePos();

        // Печь, верстак и бочки в шаблоне прижаты к одной боковой стене. Зеркало
        // по X (FRONT_BACK) переносит их к противоположной стене, не меняя
        // сторону входа — он по-прежнему смотрит во двор, к костру.
        // LEFT_RIGHT отразил бы перед/зад и развернул модуль спиной к игроку.
        // Сторону берём по самой клетке ангара, а не по раскладке: ангар
        // замыкает ряд построек и может оказаться по другую сторону от костра,
        // чем прижат весь ряд.
        Mirror mirror = mirrorToOuterWall(plan, base, plan.getWarehouseRotation(),
                WAREHOUSE_FURNITURE_DX);

        fillModuleBase(level, base, WAREHOUSE_ID, plan.getWarehouseRotation());

        CampStructurePlacer.PlacementResult result = CampStructurePlacer.placeModule(level, data, record,
                WAREHOUSE_SLOT, WAREHOUSE_ID, 0, base, plan.getWarehouseRotation(), mirror);
        if (!result.isSuccess()) {
            // Молчаливый отказ оставлял лагерь без ангара: шаблон в неверном
            // формате (несжатый .nbt) не загружался, а исключений не было.
            throw new IllegalStateException("Склад-ангар не размещён: " + result.getMessage());
        }

        // Фонарь под потолком по центру: в шаблоне его нет, а в остальных
        // модулях он висит с потолка. Клетка центра не зависит от поворота.
        BlockPos lantern = base.offset(0, 3, 0);
        if (level.getBlockState(lantern).isAir()
                && level.getBlockState(lantern.above()).isFaceSturdy(level, lantern.above(),
                Direction.DOWN)) {
            // HANGING: фонарь висит на потолке; напольный без опоры снизу
            // выпадает на ближайшем обновлении формы и оставлял клетку пустой.
            level.setBlock(lantern, Blocks.LANTERN.defaultBlockState()
                    .setValue(LanternBlock.HANGING, true), Block.UPDATE_ALL);
        }
    }

    /** Смещение мебели ангара по X шаблона: печь и верстак стоят в столбце 0. */
    private static final int WAREHOUSE_FURNITURE_DX = -2;

    /**
     * Зеркало, при котором мебель модуля встаёт к внешней стене.
     *
     * <p>Мебель шаблона прижата к одной из боковых стен: печь и верстак ангара
     * стоят в столбце {@code x = 0} при центре {@code x = 2}. Отражение по X
     * переносит их к другой стене, поэтому выбор зеркала решает, окажется
     * мебель снаружи двора или со стороны костра.
     *
     * <p>Сторону берём по клетке самого модуля, а не по раскладке: модуль
     * может стоять в углу, противоположном тому, к которому прижат весь ряд
     * построек. Смещение мебели переводится в мир той же парой «отражение,
     * затем поворот», какой пользуется вставка шаблона, и остаётся вариант,
     * уводящий мебель от центра лагеря.
     *
     * @param plan     план застройки
     * @param base     мировая клетка размещения модуля
     * @param rotation поворот вставки
     * @param localDx  смещение мебели по X шаблона от его центра
     * @return отражение для вставки шаблона
     */
    private static Mirror mirrorToOuterWall(CampSitePlanner.Plan plan, BlockPos base,
                                            Rotation rotation, int localDx) {
        BlockPos center = plan.getCenter();
        int toX = base.getX() - center.getX();
        int toZ = base.getZ() - center.getZ();
        Mirror best = Mirror.NONE;
        int bestDot = Integer.MIN_VALUE;
        for (Mirror mirror : new Mirror[]{Mirror.NONE, Mirror.FRONT_BACK}) {
            int dx = mirror == Mirror.FRONT_BACK ? -localDx : localDx;
            Direction east = rotation.rotate(Direction.EAST);
            int offX = east.getStepX() * dx;
            int offZ = east.getStepZ() * dx;
            int dot = offX * toX + offZ * toZ;
            if (dot > bestDot) {
                bestDot = dot;
                best = mirror;
            }
        }
        return best;
    }

    /** Клетка лестницы в шаблоне вышки: столбец (1, 2) у внешней стены. */
    private static final int LADDER_LOCAL_X = 1;
    private static final int LADDER_LOCAL_Z = 2;

    /**
     * Тропинка от двора к лестнице вышки.
     *
     * <p>Лестница стоит в шаблоне в столбце ({@value #LADDER_LOCAL_X},
     * {@value #LADDER_LOCAL_Z}) и упирается во внешнюю стену, а заходят на неё
     * из двора. Тропинку ведём от клетки перед лестницей наружу, к ближайшей
     * дорожке двора. Клетку под самой лестницей не трогаем: там её пол.
     *
     * @param level серверный уровень
     * @param plan  план застройки
     */
    private static void pathToWatchtowerLadder(ServerLevel level, CampSitePlanner.Plan plan) {
        CampWatchtowerLayout tower = plan.getWatchtowerLayout();
        if (tower == null) {
            return;
        }
        BlockPos base = plan.getWatchtowerPos();
        int lift = plan.getFloorY() - base.getY();
        BlockPos ladder = towerCell(base, plan.getWatchtowerRotation(),
                LADDER_LOCAL_X, LADDER_LOCAL_Z).offset(0, lift, 0);
        BlockPos center = plan.getCenter();
        // Направление считаем от самой клетки лестницы: башня стоит углом к
        // центру, и на диагонали сдвиг на клетку меняет «ближайшую» ось.
        int dx = center.getX() - ladder.getX();
        int dz = center.getZ() - ladder.getZ();
        Direction inward = Math.abs(dx) >= Math.abs(dz)
                ? (dx > 0 ? Direction.EAST : Direction.WEST)
                : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
        for (int step = 1; step <= plan.getRadius(); step++) {
            BlockPos pos = ladder.relative(inward, step);
            BlockPos ground = pos.below();
            BlockState floor = level.getBlockState(ground);
            if (floor.is(Blocks.DIRT_PATH)) {
                break;
            }
            boolean soil = floor.is(Blocks.GRASS_BLOCK) || floor.is(Blocks.DIRT)
                    || floor.is(Blocks.COARSE_DIRT);
            // Костная мука уже прорастила двор: на линии тропинки стоят трава и
            // цветы. Цветок не replaceable (в отличие от BushBlock без цветка),
            // поэтому проверяем именно растение, иначе клетка с цветком читается
            // занятой и в тропинке остаётся дырка.
            BlockState standing = level.getBlockState(pos);
            boolean plant = standing.getBlock() instanceof BushBlock || standing.canBeReplaced();
            if (!soil || !plant) {
                continue;
            }
            if (!standing.isAir()) {
                level.removeBlock(pos, false);
            }
            level.setBlock(ground, Blocks.DIRT_PATH.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    /**
     * Ящик патронов с фонарём в основании вышки.
     *
     * <p>Ставится слева от лестницы, если стоять к ней лицом, — в углу, который
     * не мешает подъёму. Без TaCZ (мод не грузится в проверках) ящика нет, и
     * фонарь тогда не ставим: висеть в воздухе ему незачем.
     *
     * @param level серверный уровень
     * @param plan  план застройки
     */
    private static void furnishWatchtower(ServerLevel level, CampSitePlanner.Plan plan) {
        if (plan.getWatchtowerLayout() == null) {
            return;
        }
        BlockPos base = plan.getWatchtowerPos();
        BlockPos crate = towerCell(base, plan.getWatchtowerRotation(),
                LADDER_LOCAL_X, LADDER_LOCAL_Z - 1)
                .offset(0, plan.getFloorY() - base.getY(), 0);
        Block ammo = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("tacz:ammo_storage"));
        if (ammo != Blocks.AIR && clearForProp(level, crate, crate.above())) {
            level.setBlock(crate, ammo.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(crate.above(), Blocks.LANTERN.defaultBlockState(), Block.UPDATE_ALL);
        }
        // Фонарь на площадке: слева от лестницы, на плитах пола. В шаблоне это
        // клетка (1,3) яруса 4 — соседняя с лестницей (1,2) с южной стороны.
        BlockPos platform = towerCell(base, plan.getWatchtowerRotation(),
                LADDER_LOCAL_X, LADDER_LOCAL_Z + 1)
                .offset(0, plan.getFloorY() + 4 - base.getY(), 0);
        if (clearForProp(level, platform, platform)) {
            level.setBlock(platform, Blocks.LANTERN.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    /**
     * Освободить клетки под реквизит от зелени, не трогая постройку.
     *
     * <p>Зелень ставится раньше реквизита и прорастает в том числе внутрь
     * вышки, поэтому проверка «клетка пустая» отменяла ящик с фонарём через
     * раз. Заменяемое растение (трава, папоротник) снимается, любой другой
     * блок считается чужим и реквизит не ставится.
     *
     * @param level  серверный уровень
     * @param first  первая клетка
     * @param second вторая клетка
     * @return {@code true}, если обе клетки свободны и готовы под реквизит
     */
    private static boolean clearForProp(ServerLevel level, BlockPos first, BlockPos second) {
        for (BlockPos pos : new BlockPos[] {first, second}) {
            BlockState state = level.getBlockState(pos);
            if (!state.isAir() && !state.canBeReplaced()) {
                return false;
            }
        }
        for (BlockPos pos : new BlockPos[] {first, second}) {
            if (!level.getBlockState(pos).isAir()) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        return true;
    }

    /**
     * Мировая клетка шаблона вышки по локальным X/Z.
     *
     * @param base     клетка размещения вышки
     * @param rotation поворот вставки
     * @param localX   локальный X шаблона
     * @param localZ   локальный Z шаблона
     * @return мировая клетка
     */
    private static BlockPos towerCell(BlockPos base, Rotation rotation, int localX, int localZ) {
        // placeModule ставит шаблон центром в base, а не углом: локальный
        // (2,2) — это и есть base, поэтому координаты шаблона сдвинуты на
        // половину габарита. Без поправки реквизит уезжал на две клетки.
        int half = CampWatchtowerLayout.FOOTPRINT / 2;
        Direction east = rotation.rotate(Direction.EAST);
        Direction south = rotation.rotate(Direction.SOUTH);
        int dx = localX - half;
        int dz = localZ - half;
        return base.offset(east.getStepX() * dx + south.getStepX() * dz, 0,
                east.getStepZ() * dx + south.getStepZ() * dz);
    }

    /**
     * Разместить ферму в слоте {@code farm} и выровнять грунт под ней.
     *
     * <p>Слот резервируется с максимальными габаритами: у {@code farm_lvl1} и
     * {@code farm_lvl2} размер 5×5×5 совпадает, но расчёт идёт от фактического
     * шаблона через {@link CampStructurePlacer} — если lvl2 когда-нибудь
     * вырастет, слот займёт его реальный габарит после той же вставки.
     *
     * <p>Подсыпка: модуль ставится на {@code floorY - 1}; если под его габаритом
     * земля ниже уровня двора, выравнивание выполняется dirt-блоками — иначе
     * нижний слой модуля висел бы в воздухе, а пашня не имела бы опоры.
     *
     * @param level  серверный уровень
     * @param data   хранилище
     * @param record лагерь
     * @param plan   план
     */
    private static void placeFarm(ServerLevel level, CampSavedData data, CampRecord record,
                                  CampSitePlanner.Plan plan) {
        // План уже отдаёт точку на ярус ниже пола двора ({@code floorY - 1}):
        // у фермы {@code y=0} — слой грунта, и он должен лечь вровень с двором.
        BlockPos base = plan.getFarmPos();

        fillModuleBase(level, base, FARM_LVL1_ID, plan.getFarmRotation());

        CampStructurePlacer.placeModule(level, data, record, FARM_SLOT, FARM_LVL1_ID,
                0, base, plan.getFarmRotation());
    }

    /**
     * Подсыпать землю в просадках под габаритом модуля.
     *
     * <p>Нижний слой модуля встаёт на {@code base.getY()} — уровень земли
     * двора. В просадочном столбце (земля на блок ниже, проверка участка это
     * допускает) на этом уровне воздух, и нижний слой модуля висел бы.
     * Заполняется ровно этот уровень: блоки ниже не трогаются — они уже
     * грунт, а выше начался бы сам модуль.
     *
     * <p>Габарит берётся у фактически вставляемого шаблона с его поворотом:
     * у повёрнутого шаблона длины по X и Z меняются местами. Так подсыпка
     * остаётся корректной при любом повороте и смене шаблона.
     *
     * @param level    серверный уровень
     * @param base     точка размещения модуля (центр его габарита)
     * @param moduleId шаблон модуля
     * @param rotation поворот
     */
    private static void fillModuleBase(ServerLevel level, BlockPos base,
                                       ResourceLocation moduleId, Rotation rotation) {
        var templateOpt = level.getStructureManager().get(moduleId);
        if (templateOpt.isEmpty()) {
            return;
        }
        StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(rotation);
        var probe = templateOpt.get().getBoundingBox(settings, BlockPos.ZERO);
        CampModuleFootprint.Bounds bounds = CampModuleFootprint.centered(base.getX(), base.getZ(),
                probe.maxX() - probe.minX(), probe.maxZ() - probe.minZ());

        for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                BlockPos ground = new BlockPos(x, base.getY(), z);
                BlockState state = level.getBlockState(ground);
                if (!state.isAir() && !state.canBeReplaced()) {
                    continue;
                }
                level.setBlock(ground, Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    /** Поставить опору периметра. */
    private static void placePost(ServerLevel level, BlockPos pos) {
        BlockState state = ModBlocks.POST.get().defaultBlockState();
        // Опоры стоят на земле двора; для canSurvive достаточно sturdy-основания.
        level.setBlock(pos, state, Block.UPDATE_CLIENTS);
    }

    // ==================== Апгрейд слота ====================

    /**
     * Апгрейд слота фермы: {@code farm_lvl1} → {@code farm_lvl2}.
     *
     * <p>Порядок: проверить защиту изменений игрока → снять блоки старого
     * модуля → вставить новый на тех же origin и rotation → пересканировать
     * POI слота. POI собираются заново: маркеры обоих шаблонов ({@code
     * guard_post} и т.п.) и пашня — по факту блоков в мире.
     *
     * <p>Старые POI слота снимаются целиком ({@link CampRecord#replacePois}):
     * точки относятся к прежней планировке и после замены шаблона могли бы
     * указывать на воздух.
     *
     * @param level  серверный уровень
     * @param data   хранилище
     * @param record лагерь
     * @param slotId id слота
     * @param force  игнорировать флаг {@code modified} (отладочный обход)
     * @return причина отказа или {@code null} при успехе
     */
    @Nullable
    public static String upgradeFarm(ServerLevel level, CampSavedData data, CampRecord record,
                                     String slotId, boolean force) {
        CampModuleSlot slot = record.getModuleSlot(slotId);
        String refusal = FarmUpgradeRules.check(slotId,
                slot == null ? null
                        : new FarmUpgradeRules.SlotState(slot.getModuleId(), slot.isModified()),
                force);
        if (refusal != null) {
            return refusal;
        }

        Rotation rotation = CampStructurePlacer.rotationFromDegrees(slot.getRotation());
        BlockPos origin = slot.getOrigin();

        // Снять старую застройку слота. Нижний слой не трогается: у ферм он
        // заменяет грунт (пашня, тропинка), и снос его в воздух оставил бы яму.
        CampStructurePlacer.clearSlot(level, slot);

        // Новые POI — после вставки: и маркеры нового шаблона, и пашня.
        CampStructurePlacer.PlacementResult result = CampStructurePlacer.placeModule(
                level, data, record, slotId, FARM_LVL2_ID, slot.getLevel(), origin, rotation);
        if (!result.isSuccess()) {
            // Слот с блоками уже снят, данные слота ещё старые. Оставляем
            // слот в данных: его границы известны, повторный вызов с force
            // или восстановление слота выполнятся поверх.
            return result.getMessage();
        }

        // POI слота пересканированы внутри placeModule: маркеры нового шаблона
        // и пашня по фактическим блокам. replacePois снял набор прежней
        // планировки целиком — висячих точек от lvl1 не остаётся.
        data.setDirty();
        return null;
    }

    // ==================== Посты ====================

    /**
     * Создать посты из POI лагеря.
     *
     * <p>Маркеры {@code poi/guard_post} в шаблонах — реальные места охраны:
     * они разворачиваются в {@link CampPost} и попадают в штат лагеря.
     * Виртуальная расстановка по кругу (бывший {@code generateWallPosts})
     * удалена: её точки не имели связи с застройкой и при генерации модулей
     * могли оказаться внутри стен или в воздухе.
     *
     * <p>Тип поста по слоту: маркер внутри вышки — {@code TOWER} (обзор
     * 360°), в прочих модулях — {@code WALL}. Точку у ворот создаёт сам
     * генератор: ворота — единственный вход, и пост у входа нужен даже без
     * соответствующего маркера в шаблоне.
     *
     * @param level  серверный уровень (нужен, чтобы выбрать ровную клетку)
     * @param record лагерь
     * @param plan   план (для позиции ворот и пола двора)
     */
    public static void createPostsFromPois(ServerLevel level, CampRecord record,
                                           CampSitePlanner.Plan plan) {
        // Пост у ворот: снаружи и строго сбоку от проёма. Прежняя клетка
        // (шаг наружу и один вбок) приходилась на край коридора подхода —
        // со стороны двора страж читался стоящим прямо перед входом.
        // Теперь это вторая клетка вдоль стены: проход свободен.
        Direction gateFacing = plan.getGateFacing();
        BlockPos gatePost = gatePostCell(level, plan);
        record.addPost(new CampPost(CampPost.Type.GATE, gatePost,
                BaseGuardianEntity.yawToTarget(gateFacing.getStepX(), gateFacing.getStepZ())));

        for (CampPoi poi : record.getPois()) {
            if (!poi.getType().startsWith(CampStructurePlacer.POI_PREFIX)) {
                continue;
            }
            if (CampStructurePlacer.FARM_PLOT_TYPE.equals(poi.getType())) {
                // Клетки пашни — рабочие точки фермеров, не посты охраны.
                continue;
            }
            CampPost.Type type = WATCHTOWER_SLOT.equals(poi.getSlotId())
                    ? CampPost.Type.TOWER : CampPost.Type.WALL;
            record.addPost(new CampPost(type, poi.getPos(), 0.0F));
        }
    }

    /**
     * Клетка поста у ворот: снаружи, в двух шагах вдоль стены от проёма.
     *
     * <p>Страж должен стоять сбоку от калитки, а не в створе: клетка в створе
     * перекрывает проход и читается как «стоит перед входом». Проём — три
     * клетки, поэтому пост выносится за его край. Берётся первая
     * ровная клетка из двух сторон стены; если рельеф неровный с обеих —
     * остаётся ближняя, и страж поднимется на неё шагом.
     *
     * @param level серверный уровень
     * @param plan  план лагеря
     * @return клетка поста в мире
     */
    public static BlockPos gatePostCell(ServerLevel level, CampSitePlanner.Plan plan) {
        Direction side = plan.getGateFacing().getClockWise();
        BlockPos outside = plan.getGatePos().relative(plan.getGateFacing());
        // Проём ворот — три клетки. Вторая клетка от центра всё ещё попадала
        // в створ: широкий страж перекрывал вход. Ставим за краем проёма.
        for (int lateral : new int[]{3, -3, 4, -4, 2, -2}) {
            BlockPos cell = outside.relative(side, lateral);
            if (standableCell(level, cell)) {
                return cell;
            }
        }
        return outside.relative(side, 3);
    }

    /** Клетка ровная: пусто в ней и над ней, под ней — твёрдая опора. */
    private static boolean standableCell(ServerLevel level, BlockPos cell) {
        return level.getBlockState(cell).getCollisionShape(level, cell).isEmpty()
                && level.getBlockState(cell.above()).getCollisionShape(level, cell.above()).isEmpty()
                && level.getBlockState(cell.below()).isFaceSturdy(level, cell.below(), Direction.UP);
    }
}