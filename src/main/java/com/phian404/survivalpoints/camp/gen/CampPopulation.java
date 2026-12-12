package com.phian404.survivalpoints.camp.gen;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.CampTents;
import com.phian404.survivalpoints.camp.layout.CampPopulationLayout;
import com.phian404.survivalpoints.camp.model.CampModuleSlot;
import com.phian404.survivalpoints.camp.model.CampPoi;
import com.phian404.survivalpoints.camp.model.CampPost;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSavedData;
import com.phian404.survivalpoints.camp.site.CampSitePlanner;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.BaseSurvivorEntity;
import com.phian404.survivalpoints.entity.role.RoleAssignmentService;
import com.phian404.survivalpoints.entity.role.SurvivorProfession;
import com.phian404.survivalpoints.entity.role.SurvivorRole;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Создание населения лагеря сразу после застройки и расстановки постов.
 *
 * <p>Вызывается только из {@link CampManager#createCamp}: при загрузке мира
 * население не восстанавливается — живые NPC сохраняются штатными средствами
 * Minecraft, погибшие не заменяются.
 *
 * <p>Частичный успех допустим: каждый житель добавляется в
 * {@link CampRecord#getResidents()} только после успешного {@code addFreshEntity}.
 * Флаг {@code populationInitialized} выставляется после завершения цикла,
 * даже если часть жителей не была создана, — это исключает дубликаты.
 */
public final class CampPopulation {

    /** Радиус спирали поиска безопасной позиции вокруг базовой клетки. */
    private static final int SEARCH_RADIUS = 3;

    /** Минимальная дистанция между NPC в блоках. */
    private static final double MIN_NPC_DISTANCE = 2.0D;

    private CampPopulation() {
    }

    /**
     * Создать население лагеря.
     *
     * @param level  серверный уровень
     * @param record лагерь, уже записанный в {@link CampSavedData} и застроенный
     * @param plan   план застройки
     */
    public static Map<UUID, BlockPos> spawn(ServerLevel level, CampRecord record,
                                            CampSitePlanner.Plan plan) {
        Map<UUID, BlockPos> spots = new LinkedHashMap<>();
        if (record.isPopulationInitialized()) {
            return spots;
        }

        int radius = plan.getRadius();
        List<BlockPos> placed = new ArrayList<>();

        // 1. Лидер — обычный CIVILIAN, лидерство живёт только в CampRecord.
        spawnResident(level, record, plan, local(CampPopulationLayout.leaderCell(radius)), null,
                SurvivorRole.CIVILIAN, SurvivorProfession.NONE, null, null, placed, spots, true);

        // 2. Фермер — CIVILIAN с профессией FARMER и POI пашни (если есть).
        BlockPos farmPoi = findFarmPoi(record);
        spawnResident(level, record, plan, local(CampPopulationLayout.farmerCell(radius)), null,
                SurvivorRole.CIVILIAN, SurvivorProfession.FARMER, null, farmPoi, placed, spots, false);

        // 3. Страж — GUARDIAN на свободном посту. Пост ищется до создания,
        //    чтобы не создавать стража без назначения. Ставится у самого поста:
        //    клетка раскладки у ворот теперь попадает в габарит модуля, и поиск
        //    «безопасной» клетки рядом с ней отказывал — страж не появлялся.
        CampPost post = record.getFreePost();
        if (post != null) {
            spawnResident(level, record, plan, null, post.getPos(),
                    SurvivorRole.GUARDIAN, SurvivorProfession.NONE, post, null, placed, spots, false);
        }

        // 4. Обычные выжившие: 1–2, в зависимости от удачи.
        int survivors = 1 + level.getRandom().nextInt(2);
        CampPopulationLayout.Cell[] layoutCells = CampPopulationLayout.survivorCells(radius);
        for (int i = 0; i < survivors; i++) {
            spawnResident(level, record, plan, local(layoutCells[i]), null,
                    SurvivorRole.CIVILIAN, SurvivorProfession.NONE, null, null, placed, spots, false);
        }

        // Флаг — только после полного цикла. Частичный успех тоже считается
        // завершённой генерацией: повторный спавн создал бы дубликатов.
        record.setPopulationInitialized(true);
        return spots;
    }

    /**
     * Создать одного жителя. Возврат без действия при отсутствии позиции,
     * поста или при отказе {@code addFreshEntity}.
     *
     * @param base    клетка раскладки — запасной вариант, если вход в палатку
     *                не годится ({@code null} для стража)
     * @param postPos позиция поста стража в мире; для остальных {@code null}
     */
    private static void spawnResident(ServerLevel level, CampRecord record, CampSitePlanner.Plan plan,
                                      @Nullable LocalCell base, @Nullable BlockPos postPos,
                                      SurvivorRole role, SurvivorProfession profession,
                                      @Nullable CampPost post, @Nullable BlockPos workPoiPos,
                                      List<BlockPos> placed, Map<UUID, BlockPos> spots, boolean leader) {
        BaseSurvivorEntity entity = RoleAssignmentService.create(level, role, record.getId(),
                post == null ? null : post.getId());
        if (entity == null) {
            return;
        }
        UUID identity = entity.getIdentityId();

        // Своя палатка достаётся до постановки: вход в неё — родная клетка
        // появления, чтобы днём житель не искал, где его дом. Стражу палатки
        // не положено — он стоит на посту.
        BlockPos tent = null;
        if (post == null) {
            CampTents.assign(level, record, identity);
            tent = CampTents.tentFor(level, record, identity);
        }

        BlockPos spawn = spawnCell(level, record, plan, base, postPos, tent, placed, entity);
        if (spawn == null) {
            if (tent != null) {
                CampTents.release(level, tent);
            }
            entity.discard();
            return;
        }

        entity.setProfession(profession);
        entity.setWorkPoiPos(workPoiPos);
        entity.moveTo(spawn.getX() + 0.5D, spawn.getY(), spawn.getZ() + 0.5D,
                plan.getGateFacing().toYRot(), 0.0F);
        entity.setPersistenceRequired();
        if (entity instanceof BaseGuardianEntity) {
            RoleAssignmentService.prepareGuardianEquipment(entity);
        }

        if (!level.addFreshEntity(entity)) {
            if (tent != null) {
                CampTents.release(level, tent);
            }
            entity.discard();
            return;
        }

        record.addResident(identity);
        spots.put(identity, spawn);
        if (post != null) {
            record.assignGuardian(identity, post);
        }
        if (leader) {
            record.setLeaderIdentityId(identity);
        }
        placed.add(spawn);
    }

    /**
     * Клетка появления: вход в свою палатку, у стража — пост, иначе спираль
     * вокруг клетки раскладки.
     */
    @Nullable
    private static BlockPos spawnCell(ServerLevel level, CampRecord record, CampSitePlanner.Plan plan,
                                      @Nullable LocalCell base, @Nullable BlockPos postPos,
                                      @Nullable BlockPos tent, List<BlockPos> placed, BaseSurvivorEntity entity) {
        if (postPos != null) {
            return findPostPos(level, postPos, placed, entity);
        }
        if (tent != null) {
            BlockPos entrance = CampTents.entrance(level, tent);
            if (entrance != null && isEntranceSafe(level, record, entrance, placed)) {
                return entrance;
            }
        }
        return base == null ? null : findSafePos(level, record, plan, base, placed);
    }

    /**
     * Клетка у поста стража.
     *
     * <p>Пост — реальная точка мира (POI шаблона вышки или столб у ворот), а не
     * клетка раскладки: у ворот и на вышке он стоит вне двора и внутри габарита
     * модуля, где {@link #isSafe} спавн запрещает. Поэтому здесь проверяются
     * только блоки и дистанция до уже стоящих жителей, а поиск идёт и по
     * вертикали — вышка многоярусная.
     */
    @Nullable
    private static BlockPos findPostPos(ServerLevel level, BlockPos post, List<BlockPos> placed,
                                                BaseSurvivorEntity entity) {
        for (int dx = -SEARCH_RADIUS; dx <= SEARCH_RADIUS; dx++) {
            for (int dz = -SEARCH_RADIUS; dz <= SEARCH_RADIUS; dz++) {
                for (int dy = 2; dy >= -2; dy--) {
                    BlockPos pos = post.offset(dx, dy, dz);
                    if (isStandable(level, pos, entity) && farEnough(pos, placed)) {
                        return pos;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Безопасная позиция: базовая клетка, затем спираль радиуса
     * {@link #SEARCH_RADIUS}. Позиция проверяется по блокам, слотам, POI и
     * расстоянию до уже размещённых жителей.
     */
    @Nullable
    private static BlockPos findSafePos(ServerLevel level, CampRecord record,
                                        CampSitePlanner.Plan plan, LocalCell base,
                                        List<BlockPos> placed) {
        for (int dx = -SEARCH_RADIUS; dx <= SEARCH_RADIUS; dx++) {
            for (int dz = -SEARCH_RADIUS; dz <= SEARCH_RADIUS; dz++) {
                int lx = base.x() + dx;
                int lz = base.z() + dz;
                if (lx < 1 || lz < 1 || lx >= plan.getSide() - 1 || lz >= plan.getSide() - 1) {
                    continue;
                }
                // Двор — не квадрат: у ступенчатого обвода углы вырезаны, и
                // проверка по стороне пускала жителя за забор. Спавн только
                // по клеткам формы.
                if (!plan.getShape().contains(lx, lz)) {
                    continue;
                }
                BlockPos pos = plan.localToWorld(lx, lz, plan.getFloorY());
                if (isSafe(level, record, pos, placed)) {
                    return pos;
                }
            }
        }
        return null;
    }

    /** Проверка одной позиции по правилам §4 плана. */
    private static boolean isSafe(ServerLevel level, CampRecord record, BlockPos pos,
                                  List<BlockPos> placed) {
        if (!isStandable(level, pos)) {
            return false;
        }
        for (CampModuleSlot slot : record.getModuleSlots().values()) {
            if (slot.getBounds().contains(pos)) {
                return false;
            }
        }
        for (CampPoi poi : record.getPois()) {
            if (poi.getPos().equals(pos)) {
                return false;
            }
        }
        return farEnough(pos, placed);
    }

    /**
     * Клетка входа в палатку пригодна для появления.
     *
     * <p>Отличие от {@link #isSafe}: не проверяется расстояние до уже стоящих
     * жителей. Входы двух палаток в проулке разделяет одна клетка — по общему
     * правилу второй житель не появлялся у своей палатки, а уходил на клетку
     * раскладки в стороне. Своя клетка входа занята быть не может: палатки
     * разные, а вход у каждой один.
     */
    private static boolean isEntranceSafe(ServerLevel level, CampRecord record, BlockPos pos,
                                          List<BlockPos> placed) {
        if (!isStandable(level, pos)) {
            return false;
        }
        for (CampModuleSlot slot : record.getModuleSlots().values()) {
            if (slot.getBounds().contains(pos)) {
                return false;
            }
        }
        for (CampPoi poi : record.getPois()) {
            if (poi.getPos().equals(pos)) {
                return false;
            }
        }
        return !placed.contains(pos);
    }

    /** Базовая проверка клетки: свободны ноги и голова, под ними твёрдая опора. */
    private static boolean isStandable(ServerLevel level, BlockPos pos) {
        BlockState feet = level.getBlockState(pos);
        BlockState head = level.getBlockState(pos.above());
        if (feet.blocksMotion() || head.blocksMotion()
                || !feet.getFluidState().isEmpty() || !head.getFluidState().isEmpty()) {
            return false;
        }
        return level.getBlockState(pos.below()).blocksMotion();
    }

    /**
     * Проверка позиции для конкретной сущности: базовые условия плюс полный
     * габарит её хитбокса. Используется при поиске места для стража у поста.
     */
    private static boolean isStandable(ServerLevel level, BlockPos pos, BaseSurvivorEntity entity) {
        if (!isStandable(level, pos)) {
            return false;
        }
        double dx = pos.getX() + 0.5D - entity.getX();
        double dy = pos.getY() - entity.getY();
        double dz = pos.getZ() + 0.5D - entity.getZ();
        return level.noCollision(entity, entity.getBoundingBox().move(dx, dy, dz));
    }

    /** Не ближе {@link #MIN_NPC_DISTANCE} к уже размещённым жителям. */
    private static boolean farEnough(BlockPos pos, List<BlockPos> placed) {
        for (BlockPos other : placed) {
            if (other.distSqr(pos) < MIN_NPC_DISTANCE * MIN_NPC_DISTANCE) {
                return false;
            }
        }
        return true;
    }

    /** Первая POI пашни лагеря или {@code null}, если её нет. */
    @Nullable
    private static BlockPos findFarmPoi(CampRecord record) {
        for (CampPoi poi : record.getPois()) {
            if (CampStructurePlacer.FARM_PLOT_TYPE.equals(poi.getType())) {
                return poi.getPos();
            }
        }
        return null;
    }

    /** Локальная клетка планировки. */
    private record LocalCell(int x, int z) {
    }

    private static LocalCell local(CampPopulationLayout.Cell cell) {
        return new LocalCell(cell.x(), cell.z());
    }
}
