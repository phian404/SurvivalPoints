package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.CampTents;
import com.phian404.survivalpoints.camp.block.TentBlock;
import com.phian404.survivalpoints.camp.block.fence.PostBlock;
import com.phian404.survivalpoints.camp.block.fence.SectionBlock;
import com.phian404.survivalpoints.camp.block.fence.SheetSectionBlock;
import com.phian404.survivalpoints.camp.block.fence.WireSectionBlock;
import com.phian404.survivalpoints.camp.gen.CampGenerator;
import com.phian404.survivalpoints.camp.gen.CampStructurePlacer;
import com.phian404.survivalpoints.camp.layout.CampModuleGrid;
import com.phian404.survivalpoints.camp.layout.CampPathLayout;
import com.phian404.survivalpoints.camp.layout.CampShape;
import com.phian404.survivalpoints.camp.layout.CampTentBlock;
import com.phian404.survivalpoints.camp.layout.CampWallPlan;
import com.phian404.survivalpoints.camp.layout.CampWatchtowerLayout;
import com.phian404.survivalpoints.camp.model.CampPoi;
import com.phian404.survivalpoints.camp.model.CampPost;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSavedData;
import com.phian404.survivalpoints.camp.site.CampSitePlanner;
import com.phian404.survivalpoints.camp.site.CampSiteRequest;
import com.phian404.survivalpoints.camp.blockentity.CampRadioBlockEntity;
import com.phian404.survivalpoints.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirtPathBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Сквозная генерация лагеря: планировщик, подготовка площадки, застройка,
 * посты.
 *
 * <p>До этого сценария были покрыты только вынесенные куски (деревья, правила
 * рельефа, контракты записи). Здесь проверяется связка целиком: ровная
 * площадка принимается планировщиком, двор получает пол и воздух над ним,
 * ворота закрыты створками, ферма ставит пашню, радио помнит лагерь, а посты
 * строятся из POI. Именно эта связка страхует дальнейшее разрезание
 * {@link CampGenerator}.
 */
@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class CampGenerationGameTests {

    private static final int RADIUS = 9;
    private static final int PLATFORM_Y = 160;
    private static final int PLATFORM_HALF = 17;
    private static final int PLATFORM_CLEAR = 8;

    /**
     * Мир GameTest живёт между прогонами: палатки прошлых прогонов держат
     * жильцов, и новым жителям не достаётся свободной палатки.
     */
    private static void clearOldTentResidents(ServerLevel level, CampSitePlanner.Plan plan) {
        BlockPos center = plan.getCenter();
        int r = plan.getRadius();
        for (BlockPos p : BlockPos.betweenClosed(center.getX() - r, plan.getFloorY() - 3,
                center.getZ() - r, center.getX() + r, plan.getFloorY() + 3, center.getZ() + r)) {
            if (level.getBlockState(p).getBlock() instanceof TentBlock) {
                CampTents.release(level, p.immutable());
            }
        }
    }

    /** Площадка серии: покрывает зону проверки планировщика (до ±33) с запасом. */
    private static final int SWEEP_HALF = 40;
    private static final int SWEEP_CLEAR = 20;

    /**
     * Принудительная загрузка чанков лагеря: без неё сущности жителей на краю
     * лагеря не тикают (чанк загружен, но не entity-ticking) и выпадают из
     * выборки {@code getEntitiesOfClass}. В игре чанки держит игрок.
     */
    private static void forceCampChunks(ServerLevel level, BlockPos center, int radius, boolean forced) {
        for (int chunkX = (center.getX() - radius) >> 4; chunkX <= (center.getX() + radius) >> 4; chunkX++) {
            for (int chunkZ = (center.getZ() - radius) >> 4; chunkZ <= (center.getZ() + radius) >> 4; chunkZ++) {
                level.setChunkForced(chunkX, chunkZ, forced);
            }
        }
    }

    @GameTest(template = "empty3x3x3", timeoutTicks = 600, batch = "campGeneration")
    public static void camp_is_generated_with_floor_gate_modules_and_posts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(0, 0, 0));
        int centerX = origin.getX() + 16;
        int centerZ = origin.getZ() + 16;
        buildFlatPlatform(level, centerX, centerZ);

        BlockPos request = new BlockPos(centerX, PLATFORM_Y + 1, centerZ);
        // Мир GameTest живёт между прогонами: лагерь этого теста, оставленный
        // упавшим прогоном, планировщику ничем не отличается от чужого, и
        // следующая попытка получает отказ «слишком близко».
        clearStaleCamps(level, request, RADIUS * 3);
        CampSitePlanner.Outcome outcome = CampSitePlanner.plan(level, request, RADIUS);
        if (!outcome.isSuccess()) {
            helper.fail("планировщик отказал: " + outcome.status() + " — " + outcome.getRefusal());
            return;
        }
        CampSitePlanner.Plan plan = outcome.getPlan();
        CampRecord record = new CampRecord("gametest_generation", plan.getCenter(),
                plan.getRadius(), null);
        record.setCenter(plan.getCenter());

        // Порядок как в CampManager.createCamp: запись в CampSavedData идёт до
        // застройки. Без неё onPlace радио-блока не находит лагерь и строит
        // второй лагерь в точке радио — его стена встаёт в чужой двор.
        // Палатки стоят по краю лагеря, дальше одного чанка от площадки теста;
        // без принудительной загрузки их чанки не тикают, сущности жителей не
        // видны выборке и не спят. В игре рядом игрок, и чанки тикают сами.
        forceCampChunks(level, plan.getCenter(), plan.getRadius() + 4, true);
        CampGenerator.prepareTerrain(level, plan);
        clearOldTentResidents(level, plan);
        CampManager.data(level).addCamp(record);
        try {
            CampGenerator.generate(level, plan, record);
            CampGenerator.createPostsFromPois(level, record, plan);

            expectTowerFenceAndLadderSide(helper, level, plan);
            expectTowerBaseSidesOpen(helper, level, plan);
            expectNoDiagonalSteps(helper, level, plan);
            expectNoHolesInWall(helper, level, plan);
            expectNoDanglingWire(helper, level, plan);
            expectPostTips(helper, level, plan);
            expectTowerLantern(helper, level, plan);
            expectTowerLadderPath(helper, level, plan);
            expectGunSmithPairFacing(helper);
            expectCourtyardFloor(helper, level, plan);
            expectGateIsClosed(helper, level, plan);
            expectGateMesh(helper, level, plan);
            expectGateApron(helper, level, plan);
            expectGateThreshold(helper, level, plan);
            expectCampfireAtCenter(helper, level, plan);
            expectFarmPlotsPlaced(helper, record);
            expectWorkshopsPlaced(helper, level, plan);
            expectStoragePlaced(helper, level, plan);
            expectWarehousePlaced(helper, level, plan);
            expectTentsPlaced(helper, level, plan);
            expectTreeAlive(helper, level, plan);
            expectFarmEntrancePath(helper, level, plan);
            expectGatePostExists(helper, record, plan);
        } finally {
            // Уборка ниже: жителям нужно дожить до ночи внутри палаток.
        }
        // Принудительный тикет поднимает чанк до entity-ticking не за один тик:
        // пока чанк не тикает, поиск сущностей по AABB жителя не видит. Даём
        // серверу двадцать тиков, только потом спавним.
        helper.runAfterDelay(20, () -> {
            // Клетки спавна берём прямо у CampPopulation: сразу после
            // addFreshEntity жителя ещё не видно ни по UUID, ни выборкой.
            Map<UUID, BlockPos> spots = com.phian404.survivalpoints.camp.gen.CampPopulation
                    .spawn(level, record, plan);
            String misplaced = expectSpawnAtTentEntrance(level, record, spots);
            if (misplaced != null) {
                cleanupResidents(level, record);
                helper.fail("житель появился не у входа своей палатки: " + misplaced);
                return;
            }
            level.setDayTime(14000L);
            expectTentsSleep(helper, level, record, 0);
        });
    }

    /** Жители своей записи лагеря, уже видимые в мире (по UUID). */
    private static List<com.phian404.survivalpoints.entity.BaseSurvivorNpcEntity> residents(
            ServerLevel level, CampRecord record) {
        // Выборка по AABB видит только тикающие секции, поиск по UUID — тех,
        // кого уже зарегистрировал менеджер сущностей. Берём оба источника.
        Map<UUID, com.phian404.survivalpoints.entity.BaseSurvivorNpcEntity> found = new LinkedHashMap<>();
        Set<UUID> expected = new HashSet<>(record.getResidents());
        for (com.phian404.survivalpoints.entity.BaseSurvivorNpcEntity npc
                : level.getEntitiesOfClass(com.phian404.survivalpoints.entity.BaseSurvivorNpcEntity.class,
                new net.minecraft.world.phys.AABB(record.getCenter()).inflate(record.getRadius() + 4))) {
            if (expected.contains(npc.getIdentityId())) {
                found.put(npc.getIdentityId(), npc);
            }
        }
        for (UUID id : expected) {
            if (level.getEntity(id) instanceof com.phian404.survivalpoints.entity.BaseSurvivorNpcEntity npc
                    && !npc.isRemoved()) {
                found.putIfAbsent(id, npc);
            }
        }
        return new ArrayList<>(found.values());
    }

    /**
     * Клетка появления — вход своей палатки.
     *
     * <p>Жителю без палатки клетку выдаёт раскладка, это штатный запасной
     * вариант и здесь не проверяется.
     *
     * @return описание расхождения или {@code null}, если все на месте
     */
    private static String expectSpawnAtTentEntrance(ServerLevel level, CampRecord record,
                                                    Map<UUID, BlockPos> spots) {
        StringBuilder sb = new StringBuilder();
        int checked = 0;
        for (Map.Entry<UUID, BlockPos> spot : spots.entrySet()) {
            BlockPos tent = CampTents.tentFor(level, record, spot.getKey());
            if (tent == null) {
                continue;
            }
            BlockPos entrance = CampTents.entrance(level, tent);
            checked++;
            if (entrance == null || !spot.getValue().equals(entrance)) {
                sb.append("палатка=").append(tent.toShortString())
                        .append(" вход=").append(entrance)
                        .append(" появление=").append(spot.getValue().toShortString())
                        .append("; ");
            }
        }
        if (checked == 0) {
            return "ни один житель не появился: в записи " + record.getResidents().size();
        }
        return sb.isEmpty() ? null : sb.toString();
    }

    /**
     * Ночь: каждый житель лежит в своей палатке.
     *
     * <p>Коллизия палатки не должна накрывать клетку входа: иначе житель не
     * доходит до места отдыха и остаётся на улице.
     */
    private static void expectTentsSleep(GameTestHelper helper, ServerLevel level, CampRecord record,
                                         int waited) {
        helper.runAfterDelay(20, () -> {
            level.setDayTime(14000L);
            // Смотрим сущности по UUID записи каждый раз: чанк края лагеря
            // становится entity-ticking не сразу, и житель появляется в выборке
            // позже, чем создан.
            List<com.phian404.survivalpoints.entity.BaseSurvivorNpcEntity> npcs = residents(level, record);
            StringBuilder sb = new StringBuilder("найдено=").append(npcs.size())
                    .append(" в записи=").append(record.getResidents().size())
                    .append(" жители: ");
            boolean allAsleep = !npcs.isEmpty();
            for (com.phian404.survivalpoints.entity.BaseSurvivorNpcEntity npc : npcs) {
                // Страж сюда не попадает: он BaseGuardianEntity, а не NPC.
                BlockPos tent = CampTents.tentFor(level, record, npc.getIdentityId());
                sb.append(npc.blockPosition().toShortString())
                        .append(" pose=").append(npc.getPose())
                        .append(" tent=").append(tent).append("; ");
                if (tent == null || npc.getPose() != net.minecraft.world.entity.Pose.SLEEPING) {
                    allAsleep = false;
                }
            }
            if (allAsleep || waited >= 240) {
                int tents = 0;
                int occupied = 0;
                for (int x = record.getCenter().getX() - record.getRadius();
                     x <= record.getCenter().getX() + record.getRadius(); x++) {
                    for (int z = record.getCenter().getZ() - record.getRadius();
                         z <= record.getCenter().getZ() + record.getRadius(); z++) {
                        for (int y = record.getCenter().getY() - 4;
                             y <= record.getCenter().getY() + 4; y++) {
                            if (level.getBlockEntity(new BlockPos(x, y, z))
                                    instanceof com.phian404.survivalpoints.camp.blockentity.TentBlockEntity be) {
                                tents++;
                                if (be.getResident() != null) {
                                    occupied++;
                                }
                            }
                        }
                    }
                }
                cleanupResidents(level, record);
                if (!allAsleep) {
                    throw new IllegalStateException("жители не легли в палатки: " + sb
                            + " палаток=" + tents + " занято=" + occupied);
                }
                helper.succeed();
                return;
            }
            expectTentsSleep(helper, level, record, waited + 20);
        });
    }

    /** Убирает жителей и запись лагеря, чтобы площадка не мешала следующим тестам. */
    private static void cleanupResidents(ServerLevel level, CampRecord record) {
        level.getEntitiesOfClass(com.phian404.survivalpoints.entity.BaseSurvivorEntity.class,
                new net.minecraft.world.phys.AABB(record.getCenter()).inflate(record.getRadius() + 2))
                .forEach(e -> e.discard());
        CampManager.data(level).removeCamp(record.getId());
        forceCampChunks(level, record.getCenter(), record.getRadius() + 4, false);
        level.setDayTime(1000L);
    }

    /**
     * Серия из сотни генераций: дефекты «иногда» ловятся только на серии.
     *
     * <p>Каждый лагерь получает свою площадку, планируется и строится тем же
     * путём, что и в игре, после чего проверяются инварианты, не зависящие от
     * вкуса: фонарь под крышей в каждой мастерской и в ангаре, тропинка от
     * лестницы вышки без разрывов до дорожки двора. Первый дефект печатается с
     * номером лагеря — по нему видно, на какой раскладке всё ломается.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 12000, batch = "campSweep")
    public static void camp_sweep_of_hundred_camps_keeps_invariants(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(0, 0, 0));
        // Планировщик сканирует квадрат ±radius вокруг выбранного центра, а
        // радиус поднимается до compactRadius (23..27) и центр ещё уезжает на
        // несколько клеток: площадка 35×35 в серии не покрывала зону проверки,
        // и по краям планировщик видел настоящий рельеф мира с водой. Площадку
        // берём с запасом и ставим далеко от сетки структур GameTest.
        int baseX = origin.getX() + 1024;
        int baseZ = origin.getZ() + 1024;
        int bad = 0;
        String first = null;
        for (int i = 0; i < 100; i++) {
            buildFlatPlatform(level, baseX, baseZ, SWEEP_HALF, SWEEP_CLEAR, Block.UPDATE_CLIENTS);
            // Сдвиг запроса меняет сид раскладки: сто лагерей выходят разными,
            // а весь лагерь остаётся внутри площадки.
            int jx = (i * 37) % 11 - 5;
            int jz = (i * 53) % 11 - 5;
            int centerX = baseX + jx;
            int centerZ = baseZ + jz;
            CampSitePlanner.Outcome outcome = CampSitePlanner.plan(level,
                    new BlockPos(centerX, PLATFORM_Y + 1, centerZ), RADIUS);
            if (!outcome.isSuccess()) {
                bad++;
                first = first == null ? "#" + i + " планировщик отказал: "
                        + outcome.getRefusal() : first;
                continue;
            }
            CampSitePlanner.Plan plan = outcome.getPlan();
            CampRecord record = new CampRecord("sweep_" + i, plan.getCenter(),
                    plan.getRadius(), null);
            record.setCenter(plan.getCenter());
            CampGenerator.prepareTerrain(level, plan);
            CampManager.data(level).addCamp(record);
            try {
                CampGenerator.generate(level, plan, record);
                String problem = sweepProblem(level, plan);
                if (problem != null) {
                    bad++;
                    if (first == null) {
                        first = "#" + i + ": " + problem;
                    }
                }
            } finally {
                CampManager.data(level).removeCamp(record.getId());
            }
        }
        if (bad > 0) {
            helper.fail("дефектных лагерей " + bad + " из 100, первый — " + first);
            return;
        }
        helper.succeed();
    }

    /**
     * Опоры каркаса должны стоять на земле, а не висеть над пустой клеткой.
     *
     * <p>Проверка идёт по фактическим блокам {@code survivalpoints:post} в
     * пределах лагеря: опора может стоять на ярус выше пола, если её подняли
     * вместе со склоном, и тогда сверка с клеткой плана на {@code floorY} её
     * пропускает — а в игре под опорой видна дыра.
     *
     * @return координаты висящей опоры с блоком под ней или {@code null}
     */
    private static String postBaseProblem(ServerLevel level, CampSitePlanner.Plan plan) {
        int floorY = plan.getFloorY();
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
            BlockState below = level.getBlockState(pos.below());
            if (below.isAir() || below.canBeReplaced()) {
                return "опора висит над пустой клеткой " + pos.immutable()
                        + ", под ней " + below;
            }
        }
        return null;
    }

    /** Первый инвариант серии, который нарушен, или {@code null}. */
    private static String sweepProblem(ServerLevel level, CampSitePlanner.Plan plan) {
        int floorY = plan.getFloorY();
        for (CampModuleGrid.ModuleCell room : plan.getModules()) {
            if (room.module().kind() != CampModuleGrid.Kind.WORKSHOP) {
                String stray = strayFurnitureProblem(level, plan, room, floorY);
                if (stray != null) {
                    return stray;
                }
                continue;
            }
            BlockPos center = plan.localToWorld(room.centerX(), room.centerZ(), floorY);
            boolean lantern = false;
            for (int dy = 2; dy <= 4 && !lantern; dy++) {
                lantern = level.getBlockState(center.above(dy)).is(Blocks.LANTERN);
            }
            if (!lantern) {
                return "в мастерской нет фонаря: " + center;
            }
            String gunsmith = gunsmithProblem(level, plan, room, floorY);
            if (gunsmith != null) {
                return gunsmith;
            }
        }
        String postBase = postBaseProblem(level, plan);
        if (postBase != null) {
            return postBase;
        }
        BlockPos warehouse = plan.getWarehousePos();
        if (warehouse != null && !level.getBlockState(warehouse.offset(0, 3, 0)).is(Blocks.LANTERN)) {
            return "в ангаре нет фонаря: " + warehouse
                    + " — в клетке " + level.getBlockState(warehouse.offset(0, 3, 0))
                    + ", над ней " + level.getBlockState(warehouse.offset(0, 4, 0));
        }
        return brokenTowerPath(level, plan);
    }

    /**
     * Мебель мастерской в чужом модуле.
     *
     * <p>Пара стола и верстак ставятся по формулам от центра габарита, а не по
     * клеткам шаблона, поэтому без гейта по типу модуля формула попадала в
     * свободный центр соседней комнаты и ставила вторую пару. Габарит модуля
     * смотрим на первых пяти ярусах целиком: формулы пишут в них же.
     */
    private static String strayFurnitureProblem(ServerLevel level, CampSitePlanner.Plan plan,
                                                CampModuleGrid.ModuleCell room, int floorY) {
        ResourceLocation pairId = ResourceLocation.parse("tacz:gun_smith_table");
        ResourceLocation benchId = ResourceLocation.parse("tacz:workbench_a");
        if (!BuiltInRegistries.BLOCK.containsKey(pairId)
                && !BuiltInRegistries.BLOCK.containsKey(benchId)) {
            return null;
        }
        for (int dy = 0; dy <= 4; dy++) {
            for (int lx = room.x(); lx < room.x() + CampModuleGrid.MODULE_WIDTH; lx++) {
                for (int lz = room.z(); lz < room.z() + CampModuleGrid.MODULE_WIDTH; lz++) {
                    BlockPos pos = plan.localToWorld(lx, lz, floorY + dy);
                    ResourceLocation id = BuiltInRegistries.BLOCK
                            .getKey(level.getBlockState(pos).getBlock());
                    if (id.equals(pairId) || id.equals(benchId)) {
                        return "мебель мастерской в модуле " + room.module().kind()
                                + ": " + id + " в " + pos + " (lx=" + lx + ", lz=" + lz + ")";
                    }
                }
            }
        }
        return null;
    }

    /**
     * Оружейный стол TaCZ: половинки стоят рядом и сходятся по правилу мода —
     * {@code head} лежит в клетке {@code foot.relative(facing)}.
     *
     * <p>Правило не наше: его держит {@code AbstractGunSmithTableBlock} самого
     * TaCZ, поэтому здесь и ловятся половинки, развёрнутые не той стороной.
     * Если TaCZ не загружен, проверять нечего.
     */
    private static String gunsmithProblem(ServerLevel level, CampSitePlanner.Plan plan,
                                          CampModuleGrid.ModuleCell room, int floorY) {
        ResourceLocation id = ResourceLocation.parse("tacz:gun_smith_table");
        if (!BuiltInRegistries.BLOCK.containsKey(id)) {
            return null;
        }
        Block table = BuiltInRegistries.BLOCK.get(id);
        List<BlockPos> heads = new ArrayList<>();
        List<BlockPos> feet = new ArrayList<>();
        Direction facing = null;
        List<BlockPos> tableCells = new ArrayList<>();
        for (int dy = 0; dy <= 4; dy++) {
            for (int lx = room.x(); lx < room.x() + CampModuleGrid.MODULE_WIDTH; lx++) {
                for (int lz = room.z(); lz < room.z() + CampModuleGrid.MODULE_WIDTH; lz++) {
                    BlockPos pos = plan.localToWorld(lx, lz, floorY + dy);
                    BlockState state = level.getBlockState(pos);
                    if (!state.is(table)) {
                        continue;
                    }
                    String part = stringProperty(state, "part");
                    if ("head".equals(part)) {
                        heads.add(pos.immutable());
                    } else if ("foot".equals(part)) {
                        feet.add(pos.immutable());
                    }
                    if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
                        facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
                    }
                    tableCells.add(pos.immutable());
                }
            }
        }
        if (heads.size() != 1 || feet.size() != 1) {
            Set<String> ids = new TreeSet<>();
            for (int dy = 0; dy <= 1; dy++) {
                for (int lx = room.x(); lx < room.x() + CampModuleGrid.MODULE_WIDTH; lx++) {
                    for (int lz = room.z(); lz < room.z() + CampModuleGrid.MODULE_WIDTH; lz++) {
                        BlockState state = level.getBlockState(plan.localToWorld(lx, lz, floorY + dy));
                        if (!state.isAir()) {
                            ids.add(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
                        }
                    }
                }
            }
            BlockPos probe = plan.localToWorld(room.x(), room.z(), floorY);
            return "оружейный стол TaCZ развалился: head=" + heads + ", foot=" + feet
                    + ", комната lx=" + room.x() + " lz=" + room.z() + " floorY=" + floorY
                    + " угол=" + probe + ", блоки комнаты " + ids;
        }
        if (facing == null) {
            return "у оружейного стола нет facing: " + heads.get(0);
        }
        if (!heads.get(0).equals(feet.get(0).relative(facing))) {
            return "половинки оружейного стола не сходятся: head=" + heads.get(0)
                    + ", foot=" + feet.get(0) + ", facing=" + facing;
        }
        // Правило TaCZ связывает половинки, но не говорит, куда смотрит
        // фронтон модели. Он перпендикулярен оси пары: с одной стороны
        // открытая комната, с другой — дощатая стойка. Стол, повёрнутый
        // спиной, проходит проверку половинок, но работает от стены.
        // Спинка модели — ПРОТИВ часовой от facing (проверено в игре: при
        // facing = east доска смотрела на север, в комнату), поэтому перед —
        // по часовой, а стойка за спиной — против часовой.
        Direction tableFront = facing.getClockWise();
        for (BlockPos cell : tableCells) {
            BlockState inFront = level.getBlockState(cell.relative(tableFront));
            if (!inFront.isAir()) {
                return "оружейный стол смотрит спиной к комнате: перед клеткой " + cell
                        + " стоит " + BuiltInRegistries.BLOCK.getKey(inFront.getBlock());
            }
            BlockState behind = level.getBlockState(cell.relative(facing.getCounterClockWise()));
            if (behind.isAir()) {
                return "оружейный стол стоит спиной в пустоту: за клеткой " + cell + " нет стены";
            }
        }
        String tableId = missingBlockId(level, heads.get(0), "tacz:gun_smith_table");
        if (tableId == null) {
            tableId = missingBlockId(level, feet.get(0), "tacz:gun_smith_table");
        }
        if (tableId != null) {
            return tableId;
        }
        for (BlockPos pos : tableCells) {
            BlockState under = level.getBlockState(pos.below());
            if (!under.is(Blocks.GRASS_BLOCK)) {
                return "под оружейным столом не дёрн: " + pos.below() + " = "
                        + BuiltInRegistries.BLOCK.getKey(under.getBlock());
            }
        }
        String benchProblem = ammoBenchProblem(level, plan, room, floorY, heads.get(0), facing);
        if (benchProblem != null) {
            return benchProblem;
        }
        // Половина без пары не рисуется, но держит коллизию: снаружи это
        // невидимый стол. Ищем такие клетки в окрестности комнаты.
        Set<BlockPos> pair = Set.of(heads.get(0), feet.get(0));
        BlockPos corner = plan.localToWorld(room.x(), room.z(), floorY);
        for (int dx = -3; dx <= CampModuleGrid.MODULE_WIDTH + 3; dx++) {
            for (int dz = -3; dz <= CampModuleGrid.MODULE_WIDTH + 3; dz++) {
                for (int dy = -2; dy <= 4; dy++) {
                    BlockPos pos = corner.offset(dx, dy, dz);
                    BlockState state = level.getBlockState(pos);
                    if (!state.is(table) || pair.contains(pos)) {
                        continue;
                    }
                    return "лишняя половина стола TaCZ: " + pos + " " + state
                            + ", пара " + pair + ", комната " + corner;
                }
            }
        }
        return null;
    }

    /**
     * Проверить верстак для боеприпасов: он стоит в мастерской у стены.
     *
     * <p>Две беды, которые видно только в игре. Первая: {@code facing} у блоков
     * TaCZ не поворачивается вместе с шаблоном — мод не переопределяет
     * {@code rotate/mirror}, поэтому в повёрнутом модуле верстак смотрит в
     * стену спиной. Вторая: модель рисует рендерер по
     * {@code BlockEntity.getId()}, и без тега {@code BlockId} клетка держит
     * коллизию, но не рисуется — невидимый верстак.
     *
     * @param level  серверный уровень
     * @param plan   план лагеря
     * @param room   клетка мастерской
     * @param floorY ярус пола
     * @return описание дефекта или {@code null}
     */
    private static String ammoBenchProblem(ServerLevel level, CampSitePlanner.Plan plan,
                                           CampModuleGrid.ModuleCell room, int floorY,
                                           BlockPos tableHead, Direction tableFacing) {
        ResourceLocation id = ResourceLocation.parse("tacz:workbench_a");
        if (!BuiltInRegistries.BLOCK.containsKey(id)) {
            return null;
        }
        Block bench = BuiltInRegistries.BLOCK.get(id);
        List<BlockPos> benches = new ArrayList<>();
        for (int dy = 0; dy <= 4; dy++) {
            for (int lx = room.x(); lx < room.x() + CampModuleGrid.MODULE_WIDTH; lx++) {
                for (int lz = room.z(); lz < room.z() + CampModuleGrid.MODULE_WIDTH; lz++) {
                    BlockPos pos = plan.localToWorld(lx, lz, floorY + dy);
                    BlockState state = level.getBlockState(pos);
                    if (!state.is(bench)) {
                        continue;
                    }
                    benches.add(pos.immutable());
                    String missing = missingBlockId(level, pos, "tacz:ammo_workbench");
                    if (missing != null) {
                        return missing;
                    }
                    if (!state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
                        return "у верстака для боеприпасов нет facing: " + pos;
                    }
                    Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
                    BlockState front = level.getBlockState(pos.relative(facing));
                    BlockState back = level.getBlockState(pos.relative(facing.getOpposite()));
                    if (!front.isAir() || back.isAir()) {
                        return "верстак для боеприпасов стоит спиной к комнате: " + pos
                                + " facing=" + facing + ", перед " + front + ", за спиной " + back;
                    }
                    BlockState under = level.getBlockState(pos.below());
                    if (!under.is(Blocks.GRASS_BLOCK)) {
                        return "под верстаком для боеприпасов не дёрн: " + pos.below()
                                + " = " + BuiltInRegistries.BLOCK.getKey(under.getBlock());
                    }
                }
            }
        }
        if (benches.size() != 1) {
            return "верстаков для боеприпасов в комнате: " + benches.size() + " " + benches;
        }
        // Верстак стоит вплотную к паре со стороны головы: раскладка мастерской
        // держит группу из трёх клеток поперёк фронта — верстак, голова, нога —
        // и клетка с другой стороны ноги или через проход означает, что группу
        // сдвинули или развернули не тем боком. Спинка модели — против часовой
        // от facing (проверено в игре), поэтому голова западнее ноги при фронте
        // на север, а верстак — ещё западнее: игрок у входа видит его справа.
        BlockPos benchPos = benches.get(0).immutable();
        BlockPos foot = tableHead.relative(tableFacing.getOpposite());
        BlockPos expected = tableHead.relative(tableFacing);
        if (!benchPos.equals(expected)) {
            return "верстак для боеприпасов стоит не вплотную к оружейному столу: " + benchPos
                    + ", ожидали " + expected + " (head=" + tableHead + ", foot=" + foot
                    + ", facing=" + tableFacing + ")";
        }
        return null;
    }

    /**
     * Проверить тег {@code BlockId} у мебели TaCZ.
     *
     * @param level    серверный уровень
     * @param pos      клетка мебели
     * @param expected ожидаемая запись каталога TaCZ
     * @return описание дефекта или {@code null}
     */
    private static String missingBlockId(ServerLevel level, BlockPos pos, String expected) {
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity == null) {
            return "у мебели TaCZ нет BlockEntity: " + pos + ", ожидали BlockId=" + expected;
        }
        String stored = entity.saveWithoutMetadata().getString("BlockId");
        if (!expected.equals(stored)) {
            return "у мебели TaCZ пустой BlockId: " + pos + " = '" + stored
                    + "', ожидали " + expected;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static <T extends Comparable<T>> String stringProperty(BlockState state, String name) {
        for (Property<?> property : state.getProperties()) {
            if (property.getName().equals(name)) {
                return String.valueOf(state.getValue((Property<T>) property));
            }
        }
        return null;
    }

    /** Тропинка от лестницы вышки до дорожки двора без дыр. */
    private static String brokenTowerPath(ServerLevel level, CampSitePlanner.Plan plan) {
        CampWatchtowerLayout tower = plan.getWatchtowerLayout();
        if (tower == null) {
            return "вышка не размещена";
        }
        int floorY = plan.getFloorY();
        int half = CampWatchtowerLayout.FOOTPRINT / 2;
        BlockPos ladder = null;
        for (int dx = -half; dx <= half && ladder == null; dx++) {
            for (int dz = -half; dz <= half; dz++) {
                BlockPos pos = plan.localToWorld(tower.centerX() + dx, tower.centerZ() + dz,
                        floorY);
                if (level.getBlockState(pos).is(ModBlocks.PLANK_LADDER.get())) {
                    ladder = pos;
                    break;
                }
            }
        }
        if (ladder == null) {
            return "лестница вышки не найдена";
        }
        BlockPos center = plan.getCenter();
        int dx = center.getX() - ladder.getX();
        int dz = center.getZ() - ladder.getZ();
        Direction inward = Math.abs(dx) >= Math.abs(dz)
                ? (dx > 0 ? Direction.EAST : Direction.WEST)
                : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
        for (int step = 1; step <= plan.getRadius(); step++) {
            BlockPos cell = ladder.relative(inward, step);
            BlockState floor = level.getBlockState(cell.below());
            if (floor.is(Blocks.DIRT_PATH)) {
                return null;
            }
            boolean soil = floor.is(Blocks.GRASS_BLOCK) || floor.is(Blocks.DIRT)
                    || floor.is(Blocks.COARSE_DIRT);
            if (soil) {
                return "разрыв тропинки к вышке на шаге " + step + " от " + ladder;
            }
        }
        return null;
    }

    /**
     * Комнаты мастерской встали из шаблонов.
     *
     * <p>У каждой комнаты (и у каждой из трёх в угловом шаблоне) в центре под
     * крышей горит фонарь, а по углам стоят опоры {@code survivalpoints:post}.
     * Это проверяется по клеткам комнат из плана: пустая клетка ни того, ни
     * другого не даёт. Верстаки TaCZ в облаке не участвуют — мод вырезан из
     * GameTest-прогона, поэтому проверяются только общие блоки навеса.
     */
    private static void expectWorkshopsPlaced(GameTestHelper helper, ServerLevel level,
                                              CampSitePlanner.Plan plan) {
        int floorY = plan.getFloorY();
        int half = CampModuleGrid.MODULE_WIDTH / 2;
        int rooms = 0;
        for (CampModuleGrid.ModuleCell room : plan.getModules()) {
            if (room.module().kind() != CampModuleGrid.Kind.WORKSHOP) {
                continue;
            }
            rooms++;
            BlockPos center = plan.localToWorld(room.centerX(), room.centerZ(), floorY);
            boolean lantern = false;
            for (int dy = 2; dy <= 4 && !lantern; dy++) {
                lantern = level.getBlockState(center.above(dy)).is(Blocks.LANTERN);
            }
            if (!lantern) {
                helper.fail("в комнате мастерской нет фонаря под крышей: " + center);
                return;
            }
            int posts = 0;
            for (int dx = -half; dx <= half; dx += CampModuleGrid.MODULE_WIDTH - 1) {
                for (int dz = -half; dz <= half; dz += CampModuleGrid.MODULE_WIDTH - 1) {
                    if (level.getBlockState(center.offset(dx, 0, dz)).is(ModBlocks.POST.get())) {
                        posts++;
                    }
                }
            }
            if (posts < 2) {
                helper.fail("в комнате мастерской нет опор навеса: опор " + posts + " в " + center);
                return;
            }
        }
        if (rooms == 0) {
            helper.fail("в раскладке лагеря нет комнат мастерской");
        }
    }

    /**
     * Дерево модуля выросло, а не осталось пустой площадкой.
     *
     * <p>Ствол стоит по центру площадки-модуля. Клетку ствола занимает высокая
     * трава или снег от генерации мира: раньше посадка на этом молча
     * заканчивалась, и модуль оставался пустым. Проверка смотрит ствол над
     * клеткой, потому что там его и ставит посадка.
     */
    private static void expectTreeAlive(GameTestHelper helper, ServerLevel level,
                                        CampSitePlanner.Plan plan) {
        if (plan.getWatchtowerLayout() == null || !plan.hasTreeModule()) {
            return;
        }
        CampShape.Rect plot = CampModuleGrid.treePlot(plan.getShape(),
                plan.getWatchtowerLayout().side(), plan.getTentOriginZ());
        BlockPos stem = plan.localToWorld(plot.x() + plot.width() / 2,
                plot.z() + plot.depth() / 2, plan.getFloorY());
        boolean trunk = false;
        for (int dy = 1; dy <= 5 && !trunk; dy++) {
            trunk = level.getBlockState(stem.above(dy)).is(BlockTags.LOGS);
        }
        if (!trunk) {
            helper.fail("дерево модуля не выросло: над " + stem + " нет ствола");
        }
    }

    /**
     * Склад-ангар встал из шаблона рядом с мастерской.
     *
     * <p>{@code warehouse_lvl1} — вырезанная до 5×5 угловая секция: бочки,
     * печь, верстак и патронный ящик у дальней стены. Ящик TaCZ в облаке
     * вырезан из прогона, поэтому проверяются печь и бочки.
     */
    private static void expectWarehousePlaced(GameTestHelper helper, ServerLevel level,
                                              CampSitePlanner.Plan plan) {
        BlockPos base = plan.getWarehousePos();
        int barrels = 0;
        boolean furnace = false;
        boolean craftingTable = false;
        BlockPos furnacePos = null;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = 0; dy < 5; dy++) {
                    BlockState state = level.getBlockState(base.offset(dx, dy, dz));
                    if (state.is(Blocks.BARREL)) {
                        barrels++;
                    } else if (state.is(Blocks.FURNACE)) {
                        furnace = true;
                        furnacePos = base.offset(dx, dy, dz);
                    } else if (state.is(Blocks.CRAFTING_TABLE)) {
                        craftingTable = true;
                    }
                }
            }
        }
        if (barrels < 1 || !furnace || !craftingTable) {
            helper.fail("склад-ангар не встал из шаблона: бочек " + barrels
                    + ", печь " + (furnace ? "есть" : "нет")
                    + ", верстак " + (craftingTable ? "есть" : "нет")
                    + " вокруг " + base);
        }
        // Мебель стоит у внешней стены двора: в левом углу это запад, в правом —
        // восток, поэтому знак смещения печи по X берётся от центра лагеря, а не
        // от входа. Так проверка не зависит от того, какую сторону зеркалит код.
        int outerSide = Integer.signum(base.getX() - plan.getCenter().getX());
        if (outerSide == 0) {
            outerSide = plan.getLayout().westSide() ? -1 : 1;
        }
        int side = (furnacePos.getX() - base.getX()) * outerSide;
        if (side <= 0) {
            helper.fail("печь ангара стоит не у внешней стены: смещение " + side
                    + " при внешней стороне " + outerSide + " в " + base);
        }
    }

    /**
     * Склад встал из шаблона парной секцией фермы.
     *
     * <p>{@code storage_lvl1} — это левая секция фермы с бочками, верстаком
     * и полкой у общей с фермой опоры. Проверяются именно её блоки: склад,
     * собранный кодом, их не даёт, и неприехавший шаблон тоже. Габарит 5×5
     * вокруг точки размещения читается при любом повороте планировки.
     */
    private static void expectStoragePlaced(GameTestHelper helper, ServerLevel level,
                                            CampSitePlanner.Plan plan) {
        BlockPos base = plan.getStoragePos();
        int barrels = 0;
        boolean craftingTable = false;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = 0; dy < 5; dy++) {
                    BlockState state = level.getBlockState(base.offset(dx, dy, dz));
                    if (state.is(Blocks.BARREL)) {
                        barrels++;
                    } else if (state.is(Blocks.CRAFTING_TABLE)) {
                        craftingTable = true;
                    }
                }
            }
        }
        if (barrels < 2 || !craftingTable) {
            helper.fail("склад не встал из шаблона: бочек " + barrels
                    + ", верстак " + (craftingTable ? "есть" : "нет"));
        }
    }

    /**
     * Автоматический лагерь: радио-блока в нём нет, якорь записи — центр двора.
     *
     * <p>Автоматические лагеря независимы от игрока: радио ставится только
     * ручным путём. Без блока-якоря распустить лагерь разрушением нечем,
     * поэтому якорем служит центр, и запись не должна на него опираться.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 600, batch = "campGenerationAuto")
    public static void auto_camp_is_built_without_radio(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(0, 0, 0));
        // Мир GameTest переживает прогоны: тест фермера кладёт запись
        // gametest_farmer и не убирает её, а планировщик честно отказывает
        // «слишком близко». Чистим чужие записи вокруг площадки.
        clearStaleCamps(level, origin, 96);
        // Тесты идут параллельными батчами в общем мире, поэтому рядом может
        // стоять чужой лагерь и планировщик честно откажет. Сдвигаем площадку,
        // пока не найдётся свободное место: проверка не про расстояние.
        CampSitePlanner.Outcome outcome = null;
        for (int shift : new int[]{0, 16, -16, 32, -32}) {
            int centerX = origin.getX() + 16 + shift;
            int centerZ = origin.getZ() + 16;
            buildFlatPlatform(level, centerX, centerZ);
            outcome = CampSitePlanner.plan(level,
                    new CampSiteRequest(CampSiteRequest.Source.AUTO_CELL,
                            new BlockPos(centerX, PLATFORM_Y + 1, centerZ), RADIUS),
                    CampSitePlanner.SearchMode.BEST_EFFORT);
            if (outcome.isSuccess()) {
                break;
            }
        }
        if (outcome == null || !outcome.isSuccess()) {
            helper.fail("планировщик отказал: " + (outcome == null ? "нет попытки"
                    : outcome.status() + " — " + outcome.getRefusal()));
            return;
        }
        CampSitePlanner.Plan plan = outcome.getPlan();
        CampRecord record = new CampRecord("gametest_auto", plan.getCenter(),
                plan.getRadius(), null);
        record.setCenter(plan.getCenter());
        CampGenerator.prepareTerrain(level, plan);
        clearOldTentResidents(level, plan);
        CampManager.data(level).addCamp(record);
        try {
            CampGenerator.generate(level, plan, record);
            CampGenerator.createPostsFromPois(level, record, plan);

            if (!record.getAnchor().equals(plan.getCenter())) {
                helper.fail("якорь автолагеря " + record.getAnchor()
                        + " вместо центра " + plan.getCenter());
                return;
            }
        } finally {
            CampManager.data(level).removeCamp(record.getId());
        }
        helper.succeed();
    }

    /**
     * От лестницы вышки во двор ведёт дорожка, а клетка под лестницей остаётся
     * своей: пол лестницы не перекрываем.
     *
     * <p>Лестница стоит у внешней стены, заходят на неё изнутри, поэтому
     * тропинка идёт от клетки лестницы к центру двора и упирается в дорожку
     * лагеря.
     */
    private static void expectTowerLadderPath(GameTestHelper helper, ServerLevel level,
                                             CampSitePlanner.Plan plan) {
        CampWatchtowerLayout tower = plan.getWatchtowerLayout();
        if (tower == null) {
            helper.fail("вышка не размещена — тропинку проверить негде");
            return;
        }
        int floorY = plan.getFloorY();
        int half = CampWatchtowerLayout.FOOTPRINT / 2;
        BlockPos ladder = null;
        for (int dx = -half; dx <= half && ladder == null; dx++) {
            for (int dz = -half; dz <= half; dz++) {
                BlockPos pos = plan.localToWorld(tower.centerX() + dx, tower.centerZ() + dz, floorY);
                if (level.getBlockState(pos).is(ModBlocks.PLANK_LADDER.get())) {
                    ladder = pos;
                    break;
                }
            }
        }
        if (ladder == null) {
            helper.fail("лестница вышки не найдена");
            return;
        }
        if (level.getBlockState(ladder.below()).is(Blocks.DIRT_PATH)) {
            helper.fail("под лестницей вышки лежит дорожка: пол лестницы не трогаем");
            return;
        }
        BlockPos center = plan.getCenter();
        int dx = center.getX() - ladder.getX();
        int dz = center.getZ() - ladder.getZ();
        Direction inward = Math.abs(dx) >= Math.abs(dz)
                ? (dx > 0 ? Direction.EAST : Direction.WEST)
                : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
        StringBuilder seen = new StringBuilder();
        for (int step = 1; step <= 4; step++) {
            BlockPos cell = ladder.relative(inward, step);
            BlockState floor = level.getBlockState(cell.below());
            if (floor.is(Blocks.DIRT_PATH)) {
                return;
            }
            seen.append(' ').append(step).append('=').append(floor.getBlock())
                    .append('/').append(level.getBlockState(cell).getBlock());
        }
        helper.fail("от лестницы вышки во двор нет дорожки: смотрели " + inward
                + " от " + ladder + ", радиус " + plan.getRadius()
                + ", база " + plan.getWatchtowerPos()
                + ", поворот " + plan.getWatchtowerRotation()
                + ", клетки:" + seen);
    }

    /**
     * Фонарь на площадке вышки стоит на плитах пола, а не в воздухе.
     *
     * <p>Шаблон вышки ставится центром в точку слота, поэтому клетки реквизита
     * считаются со сдвигом на половину габарита. Без поправки фонарь уезжал на
     * две клетки в сторону: он оказывался за башней и висел в воздухе, потому
     * что под ним нет плит площадки.
     */
    private static void expectTowerLantern(GameTestHelper helper, ServerLevel level,
                                           CampSitePlanner.Plan plan) {
        CampWatchtowerLayout tower = plan.getWatchtowerLayout();
        if (tower == null) {
            helper.fail("вышка не размещена — фонарь проверить негде");
            return;
        }
        int floorY = plan.getFloorY();
        int half = CampWatchtowerLayout.FOOTPRINT / 2;
        List<BlockPos> found = new ArrayList<>();
        for (int dx = -half; dx <= half; dx++) {
            for (int dz = -half; dz <= half; dz++) {
                BlockPos pos = plan.localToWorld(tower.centerX() + dx, tower.centerZ() + dz,
                        floorY + 4);
                if (level.getBlockState(pos).is(Blocks.LANTERN)) {
                    found.add(pos);
                }
            }
        }
        if (found.size() != 1) {
            helper.fail("фонарей на площадке вышки " + found.size() + " вместо одного: " + found);
            return;
        }
        BlockPos lantern = found.get(0);
        if (!level.getBlockState(lantern.below()).is(Blocks.OAK_SLAB)) {
            helper.fail("фонарь висит не на плитах площадки: под ним "
                    + level.getBlockState(lantern.below()).getBlock() + " в " + lantern);
        }
    }

    /**
     * Пара оружейного стола TaCZ сводится по клеткам при любом отражении.
     *
     * <p>TaCZ считает голову как {@code foot.relative(facing)} и в
     * {@code updateShape} стирает половину, если условие не сходится. Зеркало
     * шаблона переставляет половины, поэтому ногой иногда должна стать бывшая
     * голова: направление при этом не трогается, иначе стол встаёт спиной к
     * двору.
     */
    private static void expectGunSmithPairFacing(GameTestHelper helper) {
        BlockPos foot = new BlockPos(8, 1, 8);
        for (Direction cell : Direction.Plane.HORIZONTAL) {
            BlockPos head = foot.relative(cell);
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                Direction resolved = CampStructurePlacer.gunSmithFacing(foot, head, facing);
                BlockPos newFoot = CampStructurePlacer.gunSmithFootCell(foot, head, resolved);
                BlockPos newHead = newFoot.equals(foot) ? head : foot;
                if (!newHead.equals(newFoot.relative(resolved))) {
                    helper.fail("половины не сходятся: клетка " + cell + ", направление "
                            + facing + ", нога " + newFoot);
                    return;
                }
                if (resolved != facing && facing.getAxis() == cell.getAxis()) {
                    helper.fail("направление развернуто, хотя клетки с ним сходятся: "
                            + cell + " / " + facing);
                    return;
                }
            }
        }
        BlockPos mirroredHead = foot.relative(Direction.WEST);
        if (!CampStructurePlacer.gunSmithFootCell(foot, mirroredHead, Direction.EAST)
                .equals(mirroredHead)) {
            helper.fail("зеркало: ногой должна стать бывшая голова, направление не меняется");
            return;
        }
        // Эталон — ванильный блок с HORIZONTAL_FACING: у блоков TaCZ своего
        // mirror/rotate нет, поэтому направление стола обязано меняться ровно
        // так же, как у печи, иначе пара половин разъезжается с шаблоном.
        BlockState probe = Blocks.FURNACE.defaultBlockState();
        for (Mirror mirror : Mirror.values()) {
            for (Rotation rotation : Rotation.values()) {
                for (Direction facing : Direction.Plane.HORIZONTAL) {
                    Direction vanilla = probe
                            .setValue(BlockStateProperties.HORIZONTAL_FACING, facing)
                            .mirror(mirror)
                            .rotate(rotation)
                            .getValue(BlockStateProperties.HORIZONTAL_FACING);
                    Direction ours = CampStructurePlacer.moddedFacing(facing, rotation, mirror);
                    if (ours != vanilla) {
                        helper.fail("направление стола разошлось с ванилью: facing=" + facing
                                + ", mirror=" + mirror + ", rotation=" + rotation
                                + " — ваниль " + vanilla + ", у нас " + ours);
                        return;
                    }
                }
            }
        }
    }

    /**
     * Плоская площадка под лагерь: трава на {@link #PLATFORM_Y}, земля под
     * ней и воздух сверху.
     *
     * <p>Планировщик отказывает на неровном рельефе, поэтому сценарий сам
     * готовит участок — иначе тест зависел бы от генерации мира.
     */
    private static void buildFlatPlatform(ServerLevel level, int centerX, int centerZ) {
        buildFlatPlatform(level, centerX, centerZ, PLATFORM_HALF, PLATFORM_CLEAR, Block.UPDATE_ALL);
    }

    /**
     * Площадка заданной ширины: трава на {@link #PLATFORM_Y}, земля под ней и
     * воздух сверху до {@code clear} клеток.
     *
     * <p>Флаги обновления задаёт вызывающий: карта высот пересчитывается в
     * {@code LevelChunk.setBlockState} при любой постановке, поэтому для серии,
     * где площадка перестраивается сто раз, хватает {@link Block#UPDATE_CLIENTS}.
     */
    private static void buildFlatPlatform(ServerLevel level, int centerX, int centerZ,
                                          int half, int clear, int flags) {
        int minX = centerX - half;
        int maxX = centerX + half;
        int minZ = centerZ - half;
        int maxZ = centerZ + half;
        for (int chunkX = minX >> 4; chunkX <= maxX >> 4; chunkX++) {
            for (int chunkZ = minZ >> 4; chunkZ <= maxZ >> 4; chunkZ++) {
                level.getChunk(chunkX, chunkZ);
            }
        }
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                level.setBlock(new BlockPos(x, PLATFORM_Y, z),
                        Blocks.GRASS_BLOCK.defaultBlockState(), flags);
                level.setBlock(new BlockPos(x, PLATFORM_Y - 1, z),
                        Blocks.DIRT.defaultBlockState(), flags);
                for (int y = PLATFORM_Y + 1; y <= PLATFORM_Y + clear; y++) {
                    level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), flags);
                }
            }
        }
    }

    /**
     * Между опорами вышки стоит забор с колючкой, а лестница смотрит на костёр.
     *
     * <p>Вышка занимает пять клеток линии стены: по краям — её ноги, три
     * внутренние клетки зашиты панелями и проволокой, как соседние пролёты.
     * Колонка лестницы в шаблоне смещена к стороне, обращённой во двор, поэтому
     * её горизонтальное расстояние до костра меньше, чем у центра вышки.
     */
    private static void expectTowerFenceAndLadderSide(GameTestHelper helper, ServerLevel level,
                                                      CampSitePlanner.Plan plan) {
        CampWatchtowerLayout tower = plan.getWatchtowerLayout();
        int floorY = plan.getFloorY();
        BlockPos center = plan.getCenter();
        int whole = CampWatchtowerLayout.FOOTPRINT;
        int half = whole / 2;
        int panels = 0;
        int wires = 0;
        BlockPos ladder = null;
        // Панели и проволока считаются только на линии стены: боковые грани
        // основания зашиты отдельным проходом, у них своя проверка.
        for (int offset = -half; offset <= half; offset++) {
            int lx = tower.wallX(offset);
            int lz = tower.wallZ(offset);
            for (int y = 0; y < 2; y++) {
                if (level.getBlockState(plan.localToWorld(lx, lz, floorY + y)).getBlock()
                        instanceof SectionBlock) {
                    panels++;
                }
            }
            BlockState wire = level.getBlockState(plan.localToWorld(lx, lz, floorY + 2));
            if (wire.is(ModBlocks.WIRE_SECTION.get())
                    || wire.is(ModBlocks.RUSTED_WIRE_0.get())
                    || wire.is(ModBlocks.RUSTED_WIRE_1.get())) {
                wires++;
            }
        }
        for (int dx = -half; dx <= half; dx++) {
            for (int dz = -half; dz <= half; dz++) {
                int lx = tower.centerX() + dx;
                int lz = tower.centerZ() + dz;
                for (int y = 0; y <= 3; y++) {
                    if (level.getBlockState(plan.localToWorld(lx, lz, floorY + y))
                            .is(ModBlocks.PLANK_LADDER.get())) {
                        ladder = plan.localToWorld(lx, lz, floorY + y);
                    }
                }
            }
        }
        if (panels != 6 || wires != 3) {
            helper.fail("между опорами вышки нет забора с колючкой: панелей " + panels
                    + ", проволоки " + wires + " при ожидаемых 6 и 3");
            return;
        }
        if (ladder == null) {
            helper.fail("в квадрате вышки не нашлось лестницы");
            return;
        }
        double ladderDist = Math.hypot(ladder.getX() + 0.5D - center.getX(),
                ladder.getZ() + 0.5D - center.getZ());
        BlockPos towerCenter = plan.localToWorld(tower.centerX(), tower.centerZ(), floorY);
        double towerDist = Math.hypot(towerCenter.getX() + 0.5D - center.getX(),
                towerCenter.getZ() + 0.5D - center.getZ());
        if (ladderDist > towerDist - 0.5D) {
            helper.fail("лестница вышки смотрит не на костёр: " + ladder + " на " + ladderDist
                    + " блока от центра против " + towerDist + " у вышки");
            return;
        }
        Direction ladderFacing = level.getBlockState(ladder).getValue(LadderBlock.FACING);
        int toX = Integer.signum(center.getX() - ladder.getX());
        int toZ = Integer.signum(center.getZ() - ladder.getZ());
        if (ladderFacing.getStepX() * toX + ladderFacing.getStepZ() * toZ <= 0) {
            helper.fail("лицо лестницы вышки отвернулось от костра: " + ladderFacing
                    + " в " + ladder);
        }
    }

    /**
     * Боковые грани основания вышки остаются открытыми.
     *
     * <p>Квадрат вышки стоит на линии стены, а две его грани уходят внутрь
     * двора. Если зашить и их, вокруг основания встаёт второй забор вплотную
     * к первому — на скриншотах это коробка с зазорами у ног вышки. Панели
     * стоят только на обводе двора, остальное — рама из четырёх ног.
     */
    private static void expectTowerBaseSidesOpen(GameTestHelper helper, ServerLevel level,
                                                 CampSitePlanner.Plan plan) {
        CampWatchtowerLayout tower = plan.getWatchtowerLayout();
        int floorY = plan.getFloorY();
        int half = CampWatchtowerLayout.FOOTPRINT / 2;
        boolean alongX = tower.side().runsAlongX();
        for (int side = -1; side <= 1; side += 2) {
            for (int offset = -half + 1; offset <= half - 1; offset++) {
                int lx = tower.centerX() + (alongX ? side * half : offset);
                int lz = tower.centerZ() + (alongX ? offset : side * half);
                if (plan.getShape().isBoundary(lx, lz)
                        || faceCarriesWallLine(plan, tower, lx, lz, alongX)) {
                    continue;
                }
                for (int y = 0; y < 2; y++) {
                    BlockPos pos = plan.localToWorld(lx, lz, floorY + y);
                    if (level.getBlockState(pos).getBlock() instanceof SectionBlock) {
                        helper.fail("второй забор у основания вышки: " + pos
                                + " панель " + level.getBlockState(pos));
                        return;
                    }
                }
            }
        }
    }

    /**
     * Двор проходим: под ногами твёрдый пол, над полом два свободных блока.
     */
    private static void expectCourtyardFloor(GameTestHelper helper, ServerLevel level,
                                             CampSitePlanner.Plan plan) {
        int floorY = plan.getFloorY();
        int side = plan.getSide();
        // Застройка прижата к северному краю, поэтому свободный плац — южная
        // половина двора. Вышка может врезаться в любую стену, поэтому её
        // клетки не берём.
        int[][] samples = {{side / 2, side - 4}, {6, side - 4}, {side - 4, side - 4},
                {side / 2, side - 6}};
        int checked = 0;
        for (int[] sample : samples) {
            if (plan.getWatchtowerLayout().covers(sample[0], sample[1])) {
                continue;
            }
            checked++;
            BlockPos surface = plan.localToWorld(sample[0], sample[1], floorY - 1);
            BlockState floor = level.getBlockState(surface);
            if (!floor.blocksMotion()) {
                helper.fail("под двором нет пола: " + surface + " — " + floor);
                return;
            }
            for (int dy = 0; dy <= 1; dy++) {
                BlockState above = level.getBlockState(surface.above(1 + dy));
                if (!above.isAir()) {
                    helper.fail("над двором не воздух: " + surface.above(1 + dy) + " — " + above);
                    return;
                }
            }
        }
        if (checked == 0) {
            helper.fail("все пробы двора накрыты вышкой — плац не проверить");
        }
    }

    /** Проволока держится полотном: под ней панель или опора, кроме проёма ворот. */
    private static void expectNoDanglingWire(GameTestHelper helper, ServerLevel level,
                                             CampSitePlanner.Plan plan) {
        int floorY = plan.getFloorY();
        Set<Long> gate = new HashSet<>();
        CampWallPlan.Gate gatePlan = plan.getWall().gate();
        if (gatePlan != null) {
            CampShape.Segment segment = gatePlan.segment();
            for (int i = gatePlan.from(); i <= gatePlan.to(); i++) {
                gate.add(((long) segment.xAt(i) << 32) ^ (segment.zAt(i) & 0xffffffffL));
            }
        }
        List<String> dangling = new ArrayList<>();
        int side = plan.getSide();
        for (int lx = -1; lx <= side; lx++) {
            for (int lz = -1; lz <= side; lz++) {
                BlockState wire = level.getBlockState(plan.localToWorld(lx, lz, floorY + 2));
                if (!(wire.getBlock() instanceof WireSectionBlock)) {
                    continue;
                }
                if (gate.contains(((long) lx << 32) ^ (lz & 0xffffffffL))) {
                    continue;
                }
                BlockState under = level.getBlockState(plan.localToWorld(lx, lz, floorY));
                if (!(under.getBlock() instanceof PostBlock
                        || under.getBlock() instanceof SectionBlock)) {
                    dangling.add(lx + "," + lz);
                }
            }
        }
        if (!dangling.isEmpty()) {
            helper.fail("проволока висит без полотна: " + dangling);
        }
    }

    /**
     * Наконечник стоит только на углах обвода и на стойках проёма ворот.
     *
     * <p>Угол: наконечник занимает клетку проволоки (ярус 2), поэтому в ней не
     * должно остаться полотна. Стойки проёма: наконечник — четвёртый блок
     * стойки, на нём же заканчивается колючка над проёмом (ярус 3). Клетки над
     * вышкой пропускаются: их забрал шаблон башни, и наконечника там нет.
     */
    private static void expectPostTips(GameTestHelper helper, ServerLevel level,
                                       CampSitePlanner.Plan plan) {
        int floorY = plan.getFloorY();
        List<int[]> corners = plan.getWall().cornerPosts();
        if (corners.isEmpty()) {
            helper.fail("угловых опор нет — наконечники проверить негде");
            return;
        }
        List<String> wired = new ArrayList<>();
        List<String> bare = new ArrayList<>();
        for (int[] cell : corners) {
            BlockState state = level.getBlockState(
                    plan.localToWorld(cell[0], cell[1], floorY + 2));
            if (state.is(ModBlocks.POST_TIP.get())) {
                continue;
            }
            if (state.getBlock() instanceof WireSectionBlock) {
                wired.add(cell[0] + "," + cell[1]);
            } else if (!hasTowerBodyAbove(level, plan, cell, floorY)) {
                bare.add(cell[0] + "," + cell[1]);
            }
        }
        if (!wired.isEmpty()) {
            helper.fail("на углах осталась проволока вместо наконечника: " + wired);
        }
        if (!bare.isEmpty()) {
            helper.fail("углы без наконечника: " + bare);
        }
        CampWallPlan.Gate gate = plan.getWall().gate();
        if (gate == null) {
            return;
        }
        CampShape.Segment segment = gate.segment();
        List<String> posts = new ArrayList<>();
        for (int index : new int[] {gate.from(), gate.to()}) {
            int lx = segment.xAt(index);
            int lz = segment.zAt(index);
            BlockState top = level.getBlockState(plan.localToWorld(lx, lz, floorY + 3));
            if (!top.is(ModBlocks.POST_TIP.get())) {
                posts.add(lx + "," + lz + " -> " + top.getBlock());
                continue;
            }
            // Наконечник занял место четвёртого блока стойки: под ним опора,
            // ярусом выше — уже ничего (иначе проволока снова на опоре).
            if (!(level.getBlockState(plan.localToWorld(lx, lz, floorY + 2)).getBlock()
                    instanceof PostBlock)) {
                posts.add(lx + "," + lz + " без опоры под наконечником");
            }
            if (!level.getBlockState(plan.localToWorld(lx, lz, floorY + 4)).isAir()) {
                posts.add(lx + "," + lz + " с лишним блоком над наконечником");
            }
        }
        if (!posts.isEmpty()) {
            helper.fail("стойки проёма без наконечника: " + posts);
        }
    }

    /** Клетки над опорой заняты вышкой, а не пустотой: наконечника там не будет. */
    private static boolean hasTowerBodyAbove(ServerLevel level, CampSitePlanner.Plan plan,
                                             int[] cell, int floorY) {
        for (int y = 2; y <= 4; y++) {
            if (level.getBlockState(plan.localToWorld(cell[0], cell[1], floorY + y)).isAir()) {
                return false;
            }
        }
        return true;
    }

    /**
     * В обводе двора нет дыр: каждая клетка стены занята забором.
     *
     * <p>Кроме проёма ворот — он зашит створками, а не панелью. Дыра здесь
     * значит, что клетку обвода не занёс план (её занял шаблон постройки или
     * обрезанный ряд у вышки), и сквозь неё видно двор.
     */
    private static void expectNoHolesInWall(GameTestHelper helper, ServerLevel level,
                                            CampSitePlanner.Plan plan) {
        int floorY = plan.getFloorY();
        Set<Long> gateCells = new HashSet<>();
        CampWallPlan.Gate gate = plan.getWall().gate();
        if (gate != null) {
            CampShape.Segment segment = gate.segment();
            for (int i = gate.from(); i <= gate.to(); i++) {
                gateCells.add(((long) segment.xAt(i) << 32) ^ (segment.zAt(i) & 0xffffffffL));
            }
        }
        Set<Long> seen = new HashSet<>();
        List<String> holes = new ArrayList<>();
        List<String> crossed = new ArrayList<>();
        for (CampShape.Segment segment : plan.getShape().segments()) {
            Direction.Axis axis = segment.side().runsAlongX() ? Direction.Axis.X : Direction.Axis.Z;
            axis = plan.worldAxis(axis);
            for (int i = 0; i < segment.length(); i++) {
                int lx = segment.xAt(i);
                int lz = segment.zAt(i);
                long key = ((long) lx << 32) ^ (lz & 0xffffffffL);
                if (gateCells.contains(key) || !seen.add(key)) {
                    continue;
                }
                BlockState state = level.getBlockState(plan.localToWorld(lx, lz, floorY));
                if (!(state.getBlock() instanceof PostBlock || state.getBlock() instanceof SectionBlock)) {
                    holes.add(lx + "," + lz);
                    continue;
                }
                // Панель поперёк стены — это тот же зазор, только повёрнутый:
                // линия забора разрывается и торчит наружу.
                for (int y = 0; y < 2; y++) {
                    BlockState row = level.getBlockState(plan.localToWorld(lx, lz, floorY + y));
                    if (row.getBlock() instanceof SectionBlock
                            && row.getValue(SectionBlock.AXIS) != axis) {
                        crossed.add(lx + "," + lz + "@" + y + "=" + row.getValue(SectionBlock.AXIS));
                    }
                }
            }
        }
        if (!holes.isEmpty()) {
            helper.fail("в обводе двора дыры: " + holes);
        }
        if (!crossed.isEmpty()) {
            helper.fail("панели обвода стоят поперёк стены: " + crossed);
        }
    }

    /**
     * Ворота закрыты створками: проём не остаётся дырой в стене.
     */
    private static void expectGateIsClosed(GameTestHelper helper, ServerLevel level,
                                           CampSitePlanner.Plan plan) {
        BlockState gate = level.getBlockState(plan.getGatePos());
        if (!(gate.getBlock() instanceof DoorBlock)) {
            helper.fail("в проёме ворот не створка: " + plan.getGatePos() + " — " + gate);
        }
    }

    /**
     * В проёме ворот стоит сетка, а не листы.
     *
     * <p>Полотно сетки ставит рама проёма раньше панелей. Если панель ляжет
     * поверх, ворота превращаются в глухую стену из листов: так и было, пока
     * из панелей исключалась одна центральная клетка проёма.
     */
    private static void expectGateMesh(GameTestHelper helper, ServerLevel level,
                                       CampSitePlanner.Plan plan) {
        CampWallPlan.Gate gate = plan.getWall().gate();
        if (gate == null) {
            return;
        }
        int floorY = plan.getFloorY();
        List<String> sheets = new ArrayList<>();
        for (int i = gate.from() + 1; i < gate.to(); i++) {
            if (i == gate.center()) {
                continue;
            }
            for (int y = 0; y < 2; y++) {
                int lx = gate.segment().xAt(i);
                int lz = gate.segment().zAt(i);
                BlockState state = level.getBlockState(plan.localToWorld(lx, lz, floorY + y));
                if (state.getBlock() instanceof SheetSectionBlock) {
                    sheets.add("lx=" + lx + " lz=" + lz + " y=" + y
                            + " panel=" + plan.getWall().isPanel(lx, lz)
                            + " gate i=" + i + " from=" + gate.from() + " to=" + gate.to()
                            + " cx=" + plan.getWatchtowerLayout().centerX()
                            + " cz=" + plan.getWatchtowerLayout().centerZ());
                }
            }
        }
        if (!sheets.isEmpty()) {
            helper.fail("в проёме ворот листы вместо сетки: " + sheets);
        }
    }

    /**
     * Перед калиткой пятачок три на один: три клетки в ширину, одна в глубину.
     *
     * <p>Грунт ищется по карте высот — за обводом рельеф не выровнен, и
     * проверка не должна зависеть от того, совпал ли ярус двора с поверхностью.
     */
    private static void expectGateApron(GameTestHelper helper, ServerLevel level,
                                        CampSitePlanner.Plan plan) {
        CampWallPlan.Gate gate = plan.getWall().gate();
        if (gate == null) {
            return;
        }
        CampShape.Segment segment = gate.segment();
        CampShape.Side out = segment.side();
        int center = gate.center();
        List<String> misses = new ArrayList<>();
        for (int i = center - 1; i <= center + 1; i++) {
            BlockPos target = plan.localToWorld(segment.xAt(i) + out.dx(),
                    segment.zAt(i) + out.dz(), plan.getFloorY());
            BlockPos ground = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    new BlockPos(target.getX(), level.getMinBuildHeight(), target.getZ())).below();
            if (!level.getBlockState(ground).is(Blocks.DIRT_PATH)) {
                misses.add("x=" + target.getX() + " z=" + target.getZ() + " y=" + ground.getY()
                        + " " + level.getBlockState(ground));
            }
        }
        if (!misses.isEmpty()) {
            helper.fail("перед калиткой нет пятачка три на один: " + misses
                    + " (центр " + plan.getCenter() + ", ярус " + plan.getFloorY()
                    + ", калитка " + plan.getGatePos() + ", сторона " + out + ")");
        }
    }

    /**
     * Под створкой — тропинка: дорожка вплотную к воротам не обрывается.
     */
    private static void expectGateThreshold(GameTestHelper helper, ServerLevel level,
                                            CampSitePlanner.Plan plan) {
        BlockPos ground = plan.getGatePos().below();
        BlockState state = level.getBlockState(ground);
        // Под створкой стоит своя тропинка лагеря: ванильная dirt_path рядом с
        // калиткой превращается в землю, поэтому генератор кладёт camp_gate_path.
        // Обе — DirtPathBlock, и проверке важен именно этот класс.
        if (!(state.getBlock() instanceof DirtPathBlock)) {
            helper.fail("под створкой не тропинка: " + ground + " — " + state);
        }
    }

    /**
     * В центре двора стоит костёр на траве, вокруг — восемь тропинок.
     *
     * <p>Блока-якоря в лагере нет: якорь записи — сам центр, а его метка на
     * земле — костёр.
     */
    private static void expectCampfireAtCenter(GameTestHelper helper, ServerLevel level,
                                               CampSitePlanner.Plan plan) {
        int floorY = plan.getFloorY();
        int centerX = plan.getCampfireLocalX();
        int centerZ = plan.getCampfireLocalZ();
        BlockPos fire = plan.localToWorld(centerX, centerZ, floorY);
        if (!level.getBlockState(fire).is(Blocks.CAMPFIRE)) {
            helper.fail("в центре двора нет костра: " + fire);
            return;
        }
        if (!level.getBlockState(fire.below()).is(Blocks.GRASS_BLOCK)) {
            helper.fail("под костром не трава: " + fire.below());
            return;
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                BlockPos ring = plan.localToWorld(centerX + dx, centerZ + dz, floorY - 1);
                if (!level.getBlockState(ring).is(Blocks.DIRT_PATH)) {
                    helper.fail("вокруг костра не тропинка: " + ring);
                    return;
                }
            }
        }
    }

    /**
     * Ферма поставлена: пашня размечена как POI, иначе фермерам нечего делать.
     */
    private static void expectFarmPlotsPlaced(GameTestHelper helper, CampRecord record) {
        int plots = 0;
        for (CampPoi poi : record.getPois()) {
            if (CampStructurePlacer.FARM_PLOT_TYPE.equals(poi.getType())) {
                plots++;
            }
        }
        if (plots == 0) {
            helper.fail("ферма не размечена: ни одной клетки пашни в POI");
        }
    }

    /**
     * Дорожка доводит до входа фермы.
     *
     * <p>Вход фермы — южная стена модуля: шаблон развёрнут так, что его
     * земляная дорожка смотрит на ворота. Ответвление от колонки ворот
     * ложится в строку перед входом, и эта строка должна быть вымощена
     * {@code dirt_path} — иначе к ферме ходят по траве.
     */
    private static void expectFarmEntrancePath(GameTestHelper helper, ServerLevel level,
                                               CampSitePlanner.Plan plan) {
        int row = plan.getFarmLocalZ() + CampPathLayout.FARM_ENTRANCE_OFFSET;
        int gateX = plan.getGateLocalX();
        int farmX = plan.getFarmLocalX();
        int from = Math.min(gateX, farmX);
        int to = Math.max(gateX, farmX);
        for (int x = from; x <= to; x++) {
            BlockPos ground = plan.localToWorld(x, row, plan.getFloorY() - 1);
            BlockState state = level.getBlockState(ground);
            if (!state.is(Blocks.DIRT_PATH)) {
                helper.fail("перед входом фермы нет дорожки: " + ground + " — " + state
                        + ", сверху " + level.getBlockState(ground.above())
                        + " (клетка двора " + x + "," + row + ", ворота " + gateX
                        + ", ферма " + farmX + ")");
                return;
            }
        }
    }

    /**
     * Пост у ворот создан из плана, а не из шаблона: он нужен всегда.
     *
     * <p>Страж стоит снаружи, сбоку от проёма: днём створка открыта, и он
     * выходит из лагеря.
     */
    /** Палатки стоят угловым блоком: четыре по углам 7×7, пятая снаружи, и бочка у одной. */
    private static void expectTentsPlaced(GameTestHelper helper, ServerLevel level, CampSitePlanner.Plan plan) {
        List<BlockPos> tents = new ArrayList<>();
        int radius = plan.getRadius();
        BlockPos center = plan.getCenter();
        for (int x = center.getX() - radius; x <= center.getX() + radius; x++) {
            for (int z = center.getZ() - radius; z <= center.getZ() + radius; z++) {
                for (int y = plan.getFloorY() - 1; y <= plan.getFloorY() + 2; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (level.getBlockState(pos).getBlock() instanceof TentBlock) {
                        tents.add(pos);
                    }
                }
            }
        }
        if (tents.size() < CampTents.TENT_COUNT) {
            throw new IllegalStateException("палаток в лагере " + tents.size()
                    + " из " + CampTents.TENT_COUNT);
        }
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos tent : tents) {
            minX = Math.min(minX, tent.getX());
            maxX = Math.max(maxX, tent.getX());
            minZ = Math.min(minZ, tent.getZ());
            maxZ = Math.max(maxZ, tent.getZ());
        }
        // Размах якорей сверяем с самой раскладкой проулка: ряды стоят по
        // клеткам палаток, а не по краям блока, и после сдвига западного ряда
        // число «ширина минус три» перестало совпадать с фактом.
        List<int[]> pattern = CampTentBlock.tents(0, 0);
        int patternMinX = Integer.MAX_VALUE;
        int patternMaxX = Integer.MIN_VALUE;
        int patternMinZ = Integer.MAX_VALUE;
        int patternMaxZ = Integer.MIN_VALUE;
        for (int[] cell : pattern) {
            patternMinX = Math.min(patternMinX, cell[0]);
            patternMaxX = Math.max(patternMaxX, cell[0]);
            patternMinZ = Math.min(patternMinZ, cell[1]);
            patternMaxZ = Math.max(patternMaxZ, cell[1]);
        }
        int spanX = maxX - minX;
        int spanZ = maxZ - minZ;
        int patternX = patternMaxX - patternMinX;
        int patternZ = patternMaxZ - patternMinZ;
        boolean block = (spanX == patternX && spanZ == patternZ)
                || (spanX == patternZ && spanZ == patternX);
        if (!block) {
            helper.fail("палатки стоят не проулком " + patternX + "×" + patternZ
                    + ": размах якорей " + spanX + "×" + spanZ
                    + " " + tents);
        }
        for (BlockPos tent : tents) {
            // Форма двора хранит клетки относительно центра, как CampRecord:
            // мировые координаты сравниваются со смещением на радиус.
            int localX = tent.getX() - center.getX() + radius;
            int localZ = tent.getZ() - center.getZ() + radius;
            if (!plan.getWorldShape().contains(localX, localZ)) {
                helper.fail("палатка вне двора: " + tent);
            }
            Direction door = level.getBlockState(tent).hasProperty(TentBlock.FACING)
                    ? level.getBlockState(tent).getValue(TentBlock.FACING) : null;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos ground = tent.offset(dx, -1, dz);
                    // Клетка перед входом — это и есть подход к палатке: ветка
                    // дорожки лежит вплотную к стволу и попадает в 3×3-след
                    // палатки. Под полотном ей быть нельзя, у входа — нужно.
                    if (door != null && ground.equals(tent.relative(door).below())) {
                        continue;
                    }
                    if (level.getBlockState(ground).is(net.minecraft.world.level.block.Blocks.DIRT_PATH)) {
                        helper.fail("дорожка проходит под палаткой: " + tent + " — пол " + ground);
                    }
                    // Полотно палатки растянуто на 3×3, и трава в этих клетках
                    // пробивается сквозь ткань. Уровень якоря и клетка над ним —
                    // всё, где может стоять растение.
                    for (int dy = 0; dy <= 1; dy++) {
                        BlockState plant = level.getBlockState(tent.offset(dx, dy, dz));
                        if (plant.is(Blocks.GRASS) || plant.is(Blocks.FERN)
                                || plant.is(Blocks.TALL_GRASS)) {
                            helper.fail("под палаткой трава: " + tent.offset(dx, dy, dz));
                        }
                    }
                }
            }
        }
        List<BlockPos> barrels = new ArrayList<>();
        for (int x = minX - 1; x <= maxX + 1; x++) {
            for (int z = minZ - 1; z <= maxZ + 1; z++) {
                for (int y = plan.getFloorY() - 1; y <= plan.getFloorY() + 1; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (level.getBlockState(pos).getBlock() == ModBlocks.BARREL.get()) {
                        barrels.add(pos);
                    }
                }
            }
        }
        // Бочки стоят в проулке по одной-две и только вне следов палаток:
        // клетка внутри 3×3-следа отдана полотну, бочка там режет вход.
        if (barrels.isEmpty() || barrels.size() > 2) {
            helper.fail("бочек в проулке " + barrels.size() + " из 1..2: " + barrels);
        }
        for (BlockPos barrel : barrels) {
            if (level.getBlockState(barrel.below()).is(Blocks.DIRT_PATH)
                    || level.getBlockState(barrel.below().below()).is(Blocks.DIRT_PATH)) {
                helper.fail("бочка на дорожке: " + barrel);
            }
            for (BlockPos tent : tents) {
                int dx = Math.abs(barrel.getX() - tent.getX());
                int dz = Math.abs(barrel.getZ() - tent.getZ());
                if (dx <= CampTentBlock.TENT_SPAN / 2 && dz <= CampTentBlock.TENT_SPAN / 2
                        && Math.abs(barrel.getY() - tent.getY()) <= 2) {
                    helper.fail("бочка впритык к палатке " + tent + ": " + barrel);
                }
            }
        }
        for (int i = 0; i < barrels.size(); i++) {
            for (int j = i + 1; j < barrels.size(); j++) {
                BlockPos a = barrels.get(i);
                BlockPos b = barrels.get(j);
                if (Math.abs(a.getX() - b.getX()) + Math.abs(a.getZ() - b.getZ()) < 2) {
                    helper.fail("бочки стоят впритык друг к другу: " + a + " и " + b);
                }
            }
        }
        if (!betweenTwoTents(barrels, tents)) {
            helper.fail("ни одна бочка не стоит между двумя палатками: " + barrels);
        }
    }

    /**
     * Снять лагеря прошлых прогонов вокруг площадки.
     *
     * <p>Мир GameTest сохраняется между запусками: упавший прогон оставляет
     * запись лагеря, и планировщик отказывает следующему с «слишком близко».
     * Батчи идут по очереди, так что живых чужих лагерей в этот момент нет.
     */
    private static void clearStaleCamps(ServerLevel level, BlockPos near, int range) {
        int rangeSqr = range * range;
        for (CampRecord stale : List.copyOf(CampSavedData.get(level).getCamps())) {
            if (stale.getCenter().distSqr(near) <= rangeSqr) {
                CampManager.removeCamp(level, stale.getId());
            }
        }
    }

    /** Бочка стоит в проулке между двумя палатками по одну сторону от неё. */
    private static boolean betweenTwoTents(List<BlockPos> barrels, List<BlockPos> tents) {
        for (BlockPos barrel : barrels) {
            for (Direction axis : new Direction[]{Direction.NORTH, Direction.EAST}) {
                boolean before = false;
                boolean after = false;
                for (BlockPos tent : tents) {
                    int along = axis.getAxis() == Direction.Axis.Z
                            ? tent.getZ() - barrel.getZ() : tent.getX() - barrel.getX();
                    int across = axis.getAxis() == Direction.Axis.Z
                            ? Math.abs(tent.getX() - barrel.getX()) : Math.abs(tent.getZ() - barrel.getZ());
                    if (across > 2 || Math.abs(along) > 3) {
                        continue;
                    }
                    if (along < 0) {
                        before = true;
                    } else if (along > 0) {
                        after = true;
                    }
                }
                if (before && after) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void expectGatePostExists(GameTestHelper helper, CampRecord record,
                                             CampSitePlanner.Plan plan) {
        BlockPos expected = CampGenerator.gatePostCell(helper.getLevel(), plan);
        for (CampPost post : record.getPosts()) {
            if (post.getType() == CampPost.Type.GATE) {
                if (!post.getPos().equals(expected)) {
                    helper.fail("пост у ворот стоит не там: " + post.getPos()
                            + " вместо " + expected);
                }
                // Стоять сбоку, а не в створе: смещение вдоль стены не меньше двух.
                Direction side = plan.getGateFacing().getClockWise();
                BlockPos delta = post.getPos().subtract(plan.getGatePos());
                int lateral = Math.abs(delta.getX() * side.getStepX() + delta.getZ() * side.getStepZ());
                if (lateral < 2) {
                    helper.fail("пост у ворот стоит в створе: смещение вдоль стены " + lateral);
                }
                return;
            }
        }
        helper.fail("пост у ворот не создан");
    }

    /**
     * Линия забора идёт только по ортогоналям.
     *
     * <p>На ступени обвода два пролёта сходятся углом через клетку: если обе
     * клетки поворота пустые, снаружи видно насквозь — панель кончается, а
     * следующая начинается наискосок. Раскладка дошивает клетку поворота
     * опорой, проверка ловит любой диагональный стык, оставшийся в мире.
     */
    private static void expectNoDiagonalSteps(GameTestHelper helper, ServerLevel level,
                                              CampSitePlanner.Plan plan) {
        int floorY = plan.getFloorY();
        CampShape shape = plan.getShape();
        Set<Long> wall = new HashSet<>();
        for (int z = shape.minZ() - 2; z <= shape.maxZ() + 2; z++) {
            for (int x = shape.minX() - 2; x <= shape.maxX() + 2; x++) {
                BlockState state = level.getBlockState(plan.localToWorld(x, z, floorY));
                if (state.getBlock() instanceof SectionBlock
                        || state.getBlock() instanceof PostBlock) {
                    wall.add(CampShape.key(x, z));
                }
            }
        }
        for (long key : wall) {
            int x = CampShape.keyX(key);
            int z = CampShape.keyZ(key);
            for (int dx = -1; dx <= 1; dx += 2) {
                for (int dz = -1; dz <= 1; dz += 2) {
                    if (!wall.contains(CampShape.key(x + dx, z + dz))) {
                        continue;
                    }
                    if (wall.contains(CampShape.key(x + dx, z))
                            || wall.contains(CampShape.key(x, z + dz))) {
                        continue;
                    }
                    BlockPos at = plan.localToWorld(x, z, floorY);
                    helper.fail("диагональный стык забора: " + at.getX() + "," + at.getZ());
                    return;
                }
            }
        }
    }

    /**
     * В линии забора у вышки нет одиночных щелей.
     *
     * <p>Вышка стоит в кармане у ступени обвода, и клетка между её ногами не
     * попадает ни в план, ни в клетки обвода. Если по её ряду идёт линия стены
     * двора, такая клетка обязана быть зашита панелью: иначе в линии остаётся
     * щель в клетку, и снаружи сквозь неё видно двор.
     */
    private static void expectNoOpenSlots(GameTestHelper helper, ServerLevel level,
                                          CampSitePlanner.Plan plan) {
        CampWatchtowerLayout tower = plan.getWatchtowerLayout();
        if (tower == null) {
            return;
        }
        int floorY = plan.getFloorY();
        int half = CampWatchtowerLayout.FOOTPRINT / 2;
        for (int lz = tower.centerZ() - half; lz <= tower.centerZ() + half; lz++) {
            for (int lx = tower.centerX() - half; lx <= tower.centerX() + half; lx++) {
                if (!level.getBlockState(plan.localToWorld(lx, lz, floorY)).isAir()) {
                    continue;
                }
                for (Direction.Axis axis : new Direction.Axis[]{Direction.Axis.X, Direction.Axis.Z}) {
                    int dx = axis == Direction.Axis.X ? 1 : 0;
                    int dz = axis == Direction.Axis.Z ? 1 : 0;
                    if (!fenceAt(level, plan, lx - dx, lz - dz, floorY)
                            || !fenceAt(level, plan, lx + dx, lz + dz, floorY)) {
                        continue;
                    }
                    if (!faceCarriesWallLine(plan, tower, lx, lz, axis == Direction.Axis.X)) {
                        continue;
                    }
                    BlockPos at = plan.localToWorld(lx, lz, floorY);
                    helper.fail("щель в заборе у вышки: " + at.getX() + "," + at.getZ());
                    return;
                }
            }
        }
    }

    /**
     * Ряд клетки продолжает стену двора за пределами стены самой вышки.
     *
     * <p>Обвод у стены вышки есть всегда, иначе вышка не стояла бы на линии.
     * Грань считается продолжением забора только тогда, когда по её ряду идёт
     * ещё и участок обвода вне стены вышки — там забор кончается на углу.
     */
    private static boolean faceCarriesWallLine(CampSitePlanner.Plan plan,
                                               CampWatchtowerLayout tower,
                                               int lx, int lz, boolean alongX) {
        int half = CampWatchtowerLayout.FOOTPRINT / 2;
        for (int offset = -half; offset <= half; offset++) {
            int x = lx + (alongX ? offset : 0);
            int z = lz + (alongX ? 0 : offset);
            if (plan.getShape().isBoundary(x, z) && !tower.onWallCell(x, z)) {
                return true;
            }
        }
        return false;
    }

    private static boolean fenceAt(ServerLevel level, CampSitePlanner.Plan plan,
                                   int lx, int lz, int floorY) {
        BlockState state = level.getBlockState(plan.localToWorld(lx, lz, floorY));
        return state.getBlock() instanceof SectionBlock || state.getBlock() instanceof PostBlock;
    }
}
