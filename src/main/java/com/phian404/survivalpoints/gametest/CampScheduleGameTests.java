package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.CampTents;
import com.phian404.survivalpoints.camp.block.TentBlock;
import com.phian404.survivalpoints.camp.gen.CampStructurePlacer;
import com.phian404.survivalpoints.camp.layout.CampBorder;
import com.phian404.survivalpoints.camp.model.CampPoi;
import com.phian404.survivalpoints.camp.model.CampPost;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSavedData;
import com.phian404.survivalpoints.camp.model.CampSchedule;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.BaseSurvivorEntity;
import com.phian404.survivalpoints.entity.BaseSurvivorNpcEntity;
import com.phian404.survivalpoints.entity.ai.CampGateDutyGoal;
import com.phian404.survivalpoints.entity.ai.CampRestGoal;
import com.phian404.survivalpoints.entity.ai.CampWanderGoal;
import com.phian404.survivalpoints.entity.ai.NpcLookHelper;
import com.phian404.survivalpoints.entity.ai.FarmerStandWorkGoal;
import com.phian404.survivalpoints.entity.ai.GuardPostGoal;
import com.phian404.survivalpoints.entity.role.SurvivorProfession;
import com.phian404.survivalpoints.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import net.minecraft.world.phys.AABB;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * GameTest-сценарии суточного распорядка лагеря.
 *
 * <p>Фаза считается по времени суток, поэтому сценарий просто переставляет
 * время и проверяет поведение: ночью житель ложится спать и встаёт утром,
 * страж днём стоит у ворот и уходит на вышку с наступлением ночи, а фермер
 * работает только днём.
 */
@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class CampScheduleGameTests {

    private static final String PLOT_SLOT_PREFIX = "schedule_plot_";

    /** 06:00 — рабочий день. */
    private static final long DAY_TIME = 1000L;

    /** 18:30 — вечер: работа окончена, посты пусты. */
    private static final long EVENING_TIME = 12500L;

    /** Начало вечера: за 1000 тиков до ночи тесту хватает бюджет без смены фазы. */
    private static final long REST_EVENING_TIME = 12000L;

    /** 20:00 — ночь: сон и вышки. */
    private static final long NIGHT_TIME = 14000L;

    @GameTest(template = "empty3x3x3", timeoutTicks = 700, batch = "campScheduleSleep")
    public static void civilian_sleeps_at_night_and_wakes(GameTestHelper helper) {
        platform(helper, 4);
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        BaseSurvivorNpcEntity npc = spawnNpc(helper, new BlockPos(0, 1, 0));

        CampRecord camp = new CampRecord("gametest_sleep", center, 8, null);
        CampSavedData.get(level).addCamp(camp);
        npc.setCampId(camp.getId());

        level.setDayTime(NIGHT_TIME);
        pollUntil(helper, 300, "ночью житель лёг спать", () -> {
            level.setDayTime(DAY_TIME);
            pollUntil(helper, 200, "утром житель встал", helper::succeed, () -> {
                if (npc.getPose() == Pose.SLEEPING) {
                    throw new IllegalStateException("житель всё ещё спит: " + describe(npc));
                }
            });
        }, () -> {
            if (npc.getPose() != Pose.SLEEPING) {
                throw new IllegalStateException("житель не спит: " + describe(npc));
            }
            CampRestGoal goal = restGoal(npc);
            if (goal == null || !goal.isSleeping()) {
                throw new IllegalStateException("гол отдыха не удерживает сон: " + describe(npc));
            }
            if (horizontalSqr(npc.blockPosition(), center) > 16) {
                throw new IllegalStateException("житель спит далеко от лагеря: " + describe(npc));
            }
        });
    }

    @GameTest(template = "empty3x3x3", timeoutTicks = 1400, batch = "campScheduleGuard")
    public static void guard_post_follows_schedule(GameTestHelper helper) {
        platform(helper, 7);
        ServerLevel level = helper.getLevel();
        level.setDayTime(DAY_TIME);

        BlockPos center = helper.absolutePos(new BlockPos(3, 1, 3));
        BlockPos gatePos = helper.absolutePos(new BlockPos(3, 1, 0));
        BlockPos towerPos = helper.absolutePos(new BlockPos(6, 1, 3));
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(5, 1, 5));

        CampRecord camp = new CampRecord("gametest_post", center, 10, null);
        CampPost gate = new CampPost(CampPost.Type.GATE, gatePos, 0.0F);
        CampPost tower = new CampPost(CampPost.Type.TOWER, towerPos, 0.0F);
        camp.addPost(gate);
        camp.addPost(tower);
        camp.assignGuardian(guard.getIdentityId(), gate);
        CampSavedData.get(level).addCamp(camp);
        guard.setCampId(camp.getId());
        guard.setCampPostId(gate.getId());

        // День: свой пост у ворот.
        pollUntil(helper, 400, "днём страж на воротах", () -> {
            level.setDayTime(NIGHT_TIME);
            // Ночь: вышка.
            pollUntil(helper, 400, "ночью страж на вышке", () -> {
                level.setDayTime(EVENING_TIME);
                // Вечером пост освобождается: страж отдыхает до начала
                // ночной смены, а не занимает вышку заранее.
                pollUntil(helper, 400, "вечером страж ушёл отдыхать", helper::succeed, () -> {
                    if (postGoal(guard) != null) {
                        throw new IllegalStateException("страж остался на посту вечером: "
                                + describeGuard(guard));
                    }
                    boolean resting = restGoal(guard) != null;
                    boolean wandering = false;
                    for (WrappedGoal wrapped : guard.goalSelector.getRunningGoals().toList()) {
                        if (wrapped.getGoal() instanceof CampWanderGoal) {
                            wandering = true;
                        }
                    }
                    if (!resting && !wandering) {
                        throw new IllegalStateException("вечерний отдых не запустился: "
                                + describeGuard(guard));
                    }
                    if (!guard.isWeaponHolstered()) {
                        throw new IllegalStateException("оружие не убрано на отдыхе");
                    }
                });
            }, () -> requireInCell(guard, towerPos, "ночью"));
        }, () -> requireInCell(guard, gatePos, "днём"));
    }

    /**
     * Ночью страж не остаётся за воротами: если на вышку нет подъёма,
     * он берёт пост во дворе у калитки изнутри.
     *
     * <p>Поиск пути в песочнице GameTest не работает (проверено ванильным
     * жителем в той же клетке), поэтому сценарий проверяет выбор поста, а не
     * сам проход через створку — его стража ведёт навигация в игре.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 800, batch = "campGuardNightInside")
    public static void guard_takes_post_inside_at_night(GameTestHelper helper) {
        platform(helper, 9);
        // Мир GameTest местами заходит в грунт: без чистки страж появляется
        // внутри блока.
        clearArena(helper, 9, 4);
        ServerLevel level = helper.getLevel();
        level.setDayTime(DAY_TIME);

        BlockPos center = helper.absolutePos(new BlockPos(4, 1, 4));
        // Мир GameTest живёт между прогонами: лагеря прошлых запусков в той же
        // точке мешали бы соседним сценам генерации.
        for (CampRecord stale : java.util.List.copyOf(CampSavedData.get(level).getCamps())) {
            if (stale.getCenter().equals(center)) {
                CampManager.removeCamp(level, stale.getId());
            }
        }

        BlockPos gatePos = helper.absolutePos(new BlockPos(4, 1, 7));
        BlockPos outerPost = helper.absolutePos(new BlockPos(5, 1, 8));
        BlockPos insideCell = helper.absolutePos(new BlockPos(4, 1, 6));
        wallRing(level, center, 3, gatePos);
        // FACING наружу, как у лагерной калитки: изнутри — со стороны двора.
        placeGate(level, gatePos, true, Direction.SOUTH);
        // Вышка без подъёма: пост на столбе, дойти до него нельзя.
        for (int y = 1; y <= 3; y++) {
            level.setBlock(helper.absolutePos(new BlockPos(4, y, 3)),
                    Blocks.STONE.defaultBlockState(), 3);
        }

        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(5, 1, 8));

        CampRecord camp = new CampRecord("gametest_night_inside", center, 3, null);
        camp.setGatePos(gatePos);
        CampPost gate = new CampPost(CampPost.Type.GATE, outerPost, 180.0F);
        CampPost tower = new CampPost(CampPost.Type.TOWER,
                helper.absolutePos(new BlockPos(4, 4, 3)), 0.0F);
        camp.addPost(gate);
        camp.addPost(tower);
        camp.assignGuardian(guard.getIdentityId(), gate);
        CampSavedData.get(level).addCamp(camp);
        guard.setCampId(camp.getId());
        guard.setCampPostId(gate.getId());

        pollUntil(helper, 400, "днём страж на внешнем посту", () -> {
            level.setDayTime(NIGHT_TIME);
            pollUntil(helper, 400, "ночью страж взял пост во дворе", () -> {
                CampManager.removeCamp(level, camp.getId());
                helper.succeed();
            }, () -> {
                GuardPostGoal goal = postGoal(guard);
                if (goal == null) {
                    throw new IllegalStateException("ночью у стража нет поста: "
                            + describeGuard(guard));
                }
                BlockPos post = goal.getPost().getPos();
                if (!insideYard(camp, post)) {
                    throw new IllegalStateException("ночью пост за забором: " + post
                            + " " + describeGuard(guard));
                }
                if (!post.equals(insideCell)) {
                    throw new IllegalStateException("ночью страж встал не у калитки изнутри: "
                            + post + " вместо " + insideCell + " " + describeGuard(guard));
                }
            });
        }, () -> requireInCell(guard, outerPost, "днём"));
    }

    /** Двор должен быть пустым: грунт мира GameTest оставляет блоки над полом. */
    private static void clearArena(GameTestHelper helper, int size, int height) {
        for (int x = 0; x <= size; x++) {
            for (int z = 0; z <= size; z++) {
                for (int y = 1; y <= height; y++) {
                    helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, y, z)),
                            Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
    }

    /** Клетка внутри двора, а не в полосе за забором. */
    private static boolean insideYard(CampRecord camp, BlockPos pos) {
        BlockPos center = camp.getCenter();
        return CampBorder.inside(pos.getX() - center.getX(), pos.getZ() - center.getZ(),
                camp.getRadius(), 1);
    }

    /** Забор высотой 2 по краю двора с проёмом под створку. */
    private static void wallRing(ServerLevel level, BlockPos center, int radius,
                                 BlockPos gatePos) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (Math.abs(dx) != radius && Math.abs(dz) != radius) {
                    continue;
                }
                for (int dy = 0; dy <= 1; dy++) {
                    BlockPos pos = center.offset(dx, dy, dz);
                    if (pos.equals(gatePos) || pos.equals(gatePos.above())) {
                        continue;
                    }
                    level.setBlock(pos, Blocks.OAK_FENCE.defaultBlockState(), 3);
                }
            }
        }
    }

    /**
     * Калитка не двигается сама: без NPC её некому переключить.
     *
     * <p>Раньше расхождение с расписанием закрывал сам тик лагеря. Теперь
     * створку переключает только житель или страж, поэтому пустой лагерь
     * оставляет её в прежнем положении — и открытой, и закрытой.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 300, batch = "campScheduleGate")
    public static void gate_does_not_move_without_npc(GameTestHelper helper) {
        platform(helper, 4);
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos gatePos = helper.absolutePos(new BlockPos(2, 1, 0));

        placeGate(level, gatePos, true);

        CampRecord camp = new CampRecord("gametest_gate", center, 8, null);
        camp.setGatePos(gatePos);
        CampSavedData.get(level).addCamp(camp);

        // Вечер: по расписанию створка должна быть закрыта, но в лагере никого.
        expectGate(level, gatePos, 12000L, true, "18:00 — без NPC створка не шевелится");
        // Утро: створку закрыли вручную — сама она не откроется, открывать некому.
        placeGate(level, gatePos, false);
        expectGate(level, gatePos, 0L, false, "06:00 — без NPC створка не шевелится");
        helper.succeed();
    }

    /**
     * Вечером створку закрывает житель, а не тик лагеря: гол доводит его до
     * калитки, разворачивает к ней и переключает с замахом руки. Прямого
     * переключения «за лагерь» больше нет, поэтому успех означает, что створку
     * закрыл именно NPC.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 400, batch = "campGateDutyClose")
    public static void civilian_closes_gate_at_evening(GameTestHelper helper) {
        platform(helper, 5);
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos gatePos = helper.absolutePos(new BlockPos(2, 1, 0));
        placeGate(level, gatePos, true);

        CampRecord camp = freshCamp(helper, "gametest_gate_duty_close", center, 2, gatePos);
        // Закрытый лагерь требует закрытую калитку в любую фазу суток. Время в
        // GameTest общее для всех сцен, и расписание здесь не проверить: вечер
        // может переключить соседняя сцена. Связь «вечер → закрыть» проверяет
        // gate_does_not_move_without_npc вместе с юнит-правилом Duty.CLOSE.

        BaseSurvivorNpcEntity npc = spawnNpc(helper, new BlockPos(2, 1, 3));
        npc.setCampId(camp.getId());
        camp.setClosed(true);

        pollUntil(helper, 150, "житель закрыл калитку", helper::succeed, () -> {
            CampManager.tickCamps(level);
            if (gateOpen(level, gatePos)) {
                throw new IllegalStateException("калитка ещё открыта: " + describe(npc));
            }
            if (horizontalSqr(npc.blockPosition(), gatePos) > 9) {
                throw new IllegalStateException("калитку закрыли не подходя к ней: " + describe(npc));
            }
        });
    }

    /**
     * Пока житель за забором, створка не должна шевелиться: иначе он остался
     * бы снаружи до утра. Как только он во дворе, калитка закрывается.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 700, batch = "campGateDutyWait")
    public static void gate_waits_for_resident_outside(GameTestHelper helper) {
        platform(helper, 6);
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos gatePos = helper.absolutePos(new BlockPos(2, 1, 0));
        placeGate(level, gatePos, true);

        CampRecord camp = freshCamp(helper, "gametest_gate_duty_wait", center, 2, gatePos);

        BaseSurvivorNpcEntity npc = spawnNpc(helper, new BlockPos(2, 1, 5));
        npc.setCampId(camp.getId());
        camp.setClosed(true);

        CampManager.tickCamps(level);
        if (!gateOpen(level, gatePos)) {
            helper.fail("калитка закрылась, хотя житель стоял за забором: " + describe(npc));
            return;
        }

        npc.moveTo(center.getX() + 0.5D, center.getY(), center.getZ() + 0.5D);
        npc.getNavigation().stop();
        pollUntil(helper, 500, "вошедший житель закрыл калитку", helper::succeed, () -> {
            CampManager.tickCamps(level);
            if (gateOpen(level, gatePos)) {
                throw new IllegalStateException("калитка ещё открыта: " + describe(npc));
            }
        });
    }

    /** Утром створку открывает житель — иначе снаружи не выйти на пост. */
    @GameTest(template = "empty3x3x3", timeoutTicks = 400, batch = "campGateDutyOpen")
    public static void civilian_opens_gate_by_day(GameTestHelper helper) {
        platform(helper, 5);
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos gatePos = helper.absolutePos(new BlockPos(2, 1, 0));
        placeGate(level, gatePos, false);

        CampRecord camp = freshCamp(helper, "gametest_gate_duty_open", center, 2, gatePos);

        BaseSurvivorNpcEntity npc = spawnNpc(helper, new BlockPos(2, 1, 3));
        npc.setCampId(camp.getId());

        level.setDayTime(DAY_TIME);
        pollUntil(helper, 150, "утром житель открыл калитку", helper::succeed, () -> {
            // Время в GameTest общее: соседние сцены его переставляют, поэтому
            // день выставляем перед каждой сверкой.
            level.setDayTime(DAY_TIME);
            CampManager.tickCamps(level);
            if (!gateOpen(level, gatePos)) {
                throw new IllegalStateException("калитка ещё закрыта: " + describe(npc));
            }
        });
    }

    /** Проверяем фактический проход по дорожке, утопленной на 1/16 блока. */
    @GameTest(template = "empty3x3x3", timeoutTicks = 140, batch = "campGatePathEntry")
    public static void evening_guard_walks_through_lowered_gate_path(GameTestHelper helper) {
        platform(helper, 7);
        ServerLevel level = helper.getLevel();
        BlockPos gate = helper.absolutePos(new BlockPos(3, 1, 2));
        level.setBlock(gate.below(), ModBlocks.CAMP_GATE_PATH.get().defaultBlockState(), 3);
        level.setBlock(gate.north().below(), Blocks.DIRT_PATH.defaultBlockState(), 3);
        for (int dy = 0; dy < 2; dy++) {
            level.setBlock(gate.above(dy), ModBlocks.MESH_GATE.get().defaultBlockState()
                    .setValue(DoorBlock.FACING, Direction.NORTH)
                    .setValue(DoorBlock.HALF, dy == 0 ? DoubleBlockHalf.LOWER : DoubleBlockHalf.UPPER)
                    .setValue(DoorBlock.OPEN, true), 3);
            level.setBlock(gate.east().above(dy), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(gate.west().above(dy), Blocks.STONE.defaultBlockState(), 3);
        }
        CampRecord camp = freshCamp(helper, "gametest_gate_path", gate.south(2), 2, gate);
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(1, 1, 1));
        guard.setCampId(camp.getId());
        restGoalAny(guard).forceMode(CampRestGoal.Mode.WANDER);
        level.setDayTime(REST_EVENING_TIME);
        CampManager.tickCamps(level);
        helper.onEachTick(() -> helper.assertTrue(guard.getY() < gate.getY() + 0.5D,
                "Страж прыгает у проёма при подходе сбоку " + guard.position() + " gate=" + gate
                        + " goals=" + guard.getActiveGoalNames() + " tick=" + guard.tickCount));
        helper.succeedWhen(() -> {
            helper.assertTrue(!gateOpen(level, gate), "Страж не прошёл через калитку с дорожкой: " + guard.position()
                    + " gate=" + gate + " goals=" + guard.getActiveGoalNames());
            helper.assertTrue(guard.getZ() > gate.getZ() + 1.3, "Страж остался за калиткой");
            CampManager.removeCamp(level, camp.getId());
        });
    }

    @GameTest(template = "empty3x3x3", timeoutTicks = 200, batch = "campGateEveningWander")
    public static void evening_wander_guard_can_take_gate_entry_duty(GameTestHelper helper) {
        platform(helper, 7);
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(3, 1, 3));
        BlockPos gatePos = helper.absolutePos(new BlockPos(3, 1, 1));
        placeGate(level, gatePos, true, Direction.NORTH);

        CampRecord camp = freshCamp(helper, "gametest_evening_wander_gate", center, 3, gatePos);
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(3, 1, 0));
        guard.setCampId(camp.getId());
        CampRestGoal rest = restGoalAny(guard);
        if (rest == null) {
            throw new IllegalStateException("CampRestGoal не зарегистрирован у стража");
        }
        rest.forceMode(CampRestGoal.Mode.WANDER);
        level.setDayTime(REST_EVENING_TIME);

        CampManager.tickCamps(level);
        if (!guard.getIdentityId().equals(CampManager.gateManager(camp).assignedTo())) {
            throw new IllegalStateException("вечерняя задача входа не назначена стражу: "
                    + CampManager.gateManager(camp).assignedTo());
        }

        CampGateDutyGoal gateGoal = null;
        for (WrappedGoal wrapped : guard.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof CampGateDutyGoal candidate) {
                gateGoal = candidate;
                break;
            }
        }
        if (gateGoal == null || !gateGoal.canUse()) {
            throw new IllegalStateException("стражу назначена задача калитки, но Goal её отвергает");
        }
        BlockPos expectedApproach = gatePos.relative(Direction.SOUTH, 2);
        if (!expectedApproach.equals(gateGoal.getApproach())) {
            throw new IllegalStateException("стражу выбрана клетка, хитбокс которой пересекает створку: "
                    + gateGoal.getApproach() + " вместо " + expectedApproach);
        }
        gateGoal.start();
        if (!guard.isWeaponHolstered()) {
            throw new IllegalStateException("страж не убрал арбалет на этапе входа через калитку");
        }
        gateGoal.stop();
        CampManager.removeCamp(level, camp.getId());
        helper.succeed();
    }

    /**
     * Сон не откладывает закрытие калитки до ночи.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 200, batch = "campGateEveningRest")
    public static void evening_tent_guard_closes_gate_before_rest(GameTestHelper helper) {
        platform(helper, 7);
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(3, 1, 3));
        BlockPos gatePos = helper.absolutePos(new BlockPos(3, 1, 0));
        placeGate(level, gatePos, true, Direction.NORTH);

        CampRecord camp = freshCamp(helper, "gametest_evening_rest_gate", center, 3, gatePos);
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(3, 1, 3));
        guard.setCampId(camp.getId());
        BaseSurvivorNpcEntity resident = spawnNpc(helper, new BlockPos(4, 1, 3));
        resident.setCampId(camp.getId());
        CampRestGoal rest = restGoalAny(guard);
        if (rest == null) {
            throw new IllegalStateException("CampRestGoal не зарегистрирован у стража");
        }
        rest.forceMode(CampRestGoal.Mode.TENT);
        level.setDayTime(REST_EVENING_TIME);

        CampManager.tickCamps(level);
        if (!guard.getIdentityId().equals(CampManager.gateManager(camp).assignedTo())) {
            throw new IllegalStateException("Страж должен закрыть калитку перед сном");
        }
        helper.succeedWhen(() -> {
            helper.assertTrue(!gateOpen(level, gatePos), "Калитка осталась открыта вечером");
            helper.assertTrue(guard.getY() >= gatePos.getY() && camp.isInsideCourtyard(guard.blockPosition()),
                    "Страж закрыл калитку снаружи");
            CampManager.removeCamp(level, camp.getId());
        });
    }

    /**
     * Пока страж ещё находится на внешней вышке, вечерняя задача калитки
     * не должна закрыть створку и оставить его снаружи.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100, batch = "campGateEveningTower")
    public static void evening_wander_guard_finishes_tower_descent_before_gate(GameTestHelper helper) {
        platform(helper, 7);
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(3, 1, 3));
        BlockPos gatePos = helper.absolutePos(new BlockPos(3, 1, 0));
        BlockPos towerPos = helper.absolutePos(new BlockPos(6, 4, 3));
        placeGate(level, gatePos, true, Direction.NORTH);

        CampRecord camp = freshCamp(helper, "gametest_evening_tower_gate", center, 3, gatePos);
        CampPost tower = new CampPost(CampPost.Type.TOWER, towerPos, 0.0F);
        camp.addPost(tower);
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(6, 4, 3));
        camp.assignGuardian(guard.getIdentityId(), tower);
        guard.setCampId(camp.getId());
        CampRestGoal rest = restGoalAny(guard);
        if (rest == null) {
            throw new IllegalStateException("CampRestGoal не зарегистрирован у стража");
        }
        rest.forceMode(CampRestGoal.Mode.WANDER);
        level.setDayTime(REST_EVENING_TIME);

        CampManager.tickCamps(level);
        if (CampManager.gateManager(camp).assignedTo() != null) {
            throw new IllegalStateException("калитка получила исполнителя, пока страж ещё на вышке");
        }
        CampManager.removeCamp(level, camp.getId());
        helper.succeed();
    }

    /**
     * Если калитку вручную открыли ночью, страж на вышке сначала получает
     * запрос на штатный спуск; житель не становится резервным исполнителем.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100, batch = "campGateManualOpenTower")
    public static void guard_on_tower_requests_descent_when_gate_is_opened_manually(GameTestHelper helper) {
        platform(helper, 7);
        ServerLevel level = helper.getLevel();
        level.setDayTime(NIGHT_TIME);
        BlockPos center = helper.absolutePos(new BlockPos(3, 1, 3));
        BlockPos gatePos = helper.absolutePos(new BlockPos(3, 1, 0));
        BlockPos towerPos = helper.absolutePos(new BlockPos(6, 4, 3));
        level.setBlock(towerPos.below(), Blocks.STONE.defaultBlockState(), 3);
        placeGate(level, gatePos, true);

        CampRecord camp = freshCamp(helper, "gametest_manual_gate_tower", center, 10, gatePos);
        CampPost tower = new CampPost(CampPost.Type.TOWER, towerPos, 0.0F);
        camp.addPost(tower);
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(6, 4, 3));
        camp.assignGuardian(guard.getIdentityId(), tower);
        guard.setCampId(camp.getId());
        guard.setCampPostId(tower.getId());
        BaseSurvivorNpcEntity resident = spawnNpc(helper, new BlockPos(4, 1, 3));
        resident.setCampId(camp.getId());

        CampManager.tickCamps(level);
        if (CampManager.gateManager(camp).assignedTo() != null) {
            throw new IllegalStateException("обязанность не должна переходить жителю, пока страж на вышке: "
                    + CampManager.gateManager(camp).assignedTo());
        }
        GuardPostGoal towerGoal = null;
        for (WrappedGoal wrapped : guard.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof GuardPostGoal candidate) {
                towerGoal = candidate;
                break;
            }
        }
        if (towerGoal == null || !towerGoal.mustLeaveTower(level)) {
            throw new IllegalStateException("не запрошен спуск стража с вышки перед закрытием калитки");
        }
        CampManager.removeCamp(level, camp.getId());
        helper.succeed();
    }

    /**
     * Ночью страж закрывает створку и уходит на вышку.
     *
     * <p>Калитка в приоритете у стража: задача на закрытие выдаётся ему, он
     * подходит к створке, разворачивается и закрывает её, а затем занимает
     * ночной пост на вышке. Прямого переключения лагерем больше нет.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 900, batch = "campGateDutyGuard")
    public static void gate_closes_at_night_while_guard_climbs(GameTestHelper helper) {
        platform(helper, 7);
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(3, 1, 3));
        BlockPos gatePos = helper.absolutePos(new BlockPos(3, 1, 0));
        BlockPos towerPos = helper.absolutePos(new BlockPos(6, 1, 3));
        placeGate(level, gatePos, true);

        CampRecord camp = freshCamp(helper, "gametest_gate_guard", center, 3, gatePos);
        CampPost gate = new CampPost(CampPost.Type.GATE, gatePos, 0.0F);
        CampPost tower = new CampPost(CampPost.Type.TOWER, towerPos, 0.0F);
        camp.addPost(gate);
        camp.addPost(tower);

        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(5, 1, 5));
        camp.assignGuardian(guard.getIdentityId(), gate);
        guard.setCampId(camp.getId());
        guard.setCampPostId(gate.getId());

        level.setDayTime(NIGHT_TIME);
        pollUntil(helper, 600, "ночью створка закрылась, страж ушёл на вышку", helper::succeed, () -> {
            level.setDayTime(NIGHT_TIME);
            CampManager.tickCamps(level);
            if (gateOpen(level, gatePos)) {
                throw new IllegalStateException("калитка ещё открыта: " + describeGuard(guard));
            }
            if (horizontalSqr(guard.blockPosition(), towerPos) > 4.0D) {
                throw new IllegalStateException("страж не ушёл на вышку: "
                        + describeGuard(guard));
            }
        });
    }

    /**
     * На рассвете страж не получает задачу калитки, пока не спустился с вышки.
     *
     * <p>Задача калитки приоритетнее поста. Если выдать её стражу, стоящему на
     * настиле, он бросит лестницу и пойдёт к воротам напролом — скользит по
     * краю и падает. Пока смена фазы не завершилась спуском, диспетчер обязан
     * выбрать другого исполнителя.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 700, batch = "campGateDutyDescent")
    public static void guard_on_tower_keeps_descending_before_gate_duty(GameTestHelper helper) {
        platform(helper, 7);
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(3, 1, 3));
        BlockPos gatePos = helper.absolutePos(new BlockPos(3, 1, 0));
        BlockPos towerPos = helper.absolutePos(new BlockPos(6, 4, 3));
        level.setBlock(towerPos.below(), Blocks.STONE.defaultBlockState(), 3);
        placeGate(level, gatePos, false);

        CampRecord camp = freshCamp(helper, "gametest_gate_descent", center, 10, gatePos);
        CampPost tower = new CampPost(CampPost.Type.TOWER, towerPos, 0.0F);
        camp.addPost(tower);

        level.setDayTime(NIGHT_TIME);
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(6, 4, 3));
        camp.assignGuardian(guard.getIdentityId(), tower);
        guard.setCampId(camp.getId());
        guard.setCampPostId(tower.getId());
        BaseSurvivorNpcEntity resident = spawnNpc(helper, new BlockPos(4, 1, 3));
        resident.setCampId(camp.getId());

        pollUntil(helper, 150, "страж занял вышку", () -> {
            level.setDayTime(DAY_TIME);
            pollUntil(helper, 120, "на рассвете задача калитки не забирает стража с вышки", () -> {
                level.setDayTime(DAY_TIME);
                CampManager.tickCamps(level);
                if (CampManager.gateManager(camp).assignedTo() != null) {
                    throw new IllegalStateException("задача калитки не должна уходить жителю, пока страж на настиле: "
                            + CampManager.gateManager(camp).assignedTo() + " " + describeGuard(guard));
                }
                helper.succeed();
            }, () -> {
                level.setDayTime(DAY_TIME);
                CampManager.tickCamps(level);
                if (guard.getY() < towerPos.getY() - 1.2D) {
                    throw new IllegalStateException("страж сошёл с настила до проверки: "
                            + describeGuard(guard));
                }
            });
        }, () -> {
            if (postGoal(guard) == null || !postGoal(guard).isAtPost()) {
                throw new IllegalStateException("страж не встал на вышку: " + describeGuard(guard));
            }
        });
    }

    /**
     * Открыв калитку утром, страж сразу уходит на пост снаружи.
     *
     * <p>Пост у ворот стоит за забором, поэтому после открытия страж должен
     * выйти из лагеря, а не стоять у створки несколько секунд.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 900, batch = "campGateDutyMorning")
    public static void guard_reaches_post_after_opening(GameTestHelper helper) {
        platform(helper, 7);
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(3, 1, 3));
        BlockPos gatePos = helper.absolutePos(new BlockPos(3, 1, 1));
        BlockPos postPos = helper.absolutePos(new BlockPos(3, 1, 0));
        placeGate(level, gatePos, false);

        CampRecord camp = freshCamp(helper, "gametest_gate_morning", center, 3, gatePos);
        CampPost post = new CampPost(CampPost.Type.GATE, postPos, 180.0F);
        camp.addPost(post);

        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(3, 1, 5));
        camp.assignGuardian(guard.getIdentityId(), post);
        guard.setCampId(camp.getId());
        guard.setCampPostId(post.getId());

        level.setDayTime(DAY_TIME);
        pollUntil(helper, 200, "утром страж открыл калитку", () -> {
            pollUntil(helper, 100, "после открытия страж сразу вышел на пост", helper::succeed, () -> {
                level.setDayTime(DAY_TIME);
                if (horizontalSqr(guard.blockPosition(), postPos) > 4.0D) {
                    throw new IllegalStateException("страж ещё не на посту: " + describeGuard(guard));
                }
            });
        }, () -> {
            level.setDayTime(DAY_TIME);
            CampManager.tickCamps(level);
            if (!gateOpen(level, gatePos)) {
                throw new IllegalStateException("калитка ещё закрыта: " + describeGuard(guard));
            }
        });
    }

    /**
     * Закрыв створку ночью, житель ложится спать, а не стоит во дворе.
     *
     * <p>Дежурство — временная задача: после неё житель обязан вернуться к
     * обычному распорядку, иначе он торчит посреди лагеря всю ночь.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 900, batch = "campGateDutySleep")
    public static void civilian_sleeps_after_closing_gate(GameTestHelper helper) {
        platform(helper, 5);
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos gatePos = helper.absolutePos(new BlockPos(2, 1, 0));
        placeGate(level, gatePos, true);

        CampRecord camp = freshCamp(helper, "gametest_gate_duty_sleep", center, 2, gatePos);

        BaseSurvivorNpcEntity npc = spawnNpc(helper, new BlockPos(2, 1, 3));
        npc.setCampId(camp.getId());

        level.setDayTime(NIGHT_TIME);
        pollUntil(helper, 300, "ночью житель закрыл калитку", () -> {
            pollUntil(helper, 300, "после дежурства житель лёг спать", helper::succeed, () -> {
                level.setDayTime(NIGHT_TIME);
                if (npc.getPose() != Pose.SLEEPING || restGoal(npc) == null) {
                    throw new IllegalStateException("житель не спит: " + describe(npc)
                            + " isSleeping=" + npc.isSleeping());
                }
            });
        }, () -> {
            level.setDayTime(NIGHT_TIME);
            CampManager.tickCamps(level);
            if (gateOpen(level, gatePos)) {
                throw new IllegalStateException("калитка ещё открыта: " + describe(npc));
            }
        });
    }

    /**
     * Свежая сцена: без NPC прошлых прогонов и без старых записей лагеря.
     *
     * <p>Мир GameTest переживает перезапуск, а записи лагерей хранятся в
     * {@code CampSavedData} вечно. Старая запись, указывающая на ту же створку,
     * переключала бы её напрямую — и проверка «закрыл житель» ничего не значила.
     */
    private static CampRecord freshCamp(GameTestHelper helper, String name,
                                        BlockPos center, int radius, BlockPos gatePos) {
        BlockPos from = helper.absolutePos(new BlockPos(-1, -2, -1));
        BlockPos to = helper.absolutePos(new BlockPos(7, 4, 7)).offset(1, 1, 1);
        AABB area = new AABB(from, to);
        for (Entity leftover : helper.getLevel().getEntitiesOfClass(Entity.class, area,
                entity -> entity instanceof Mob || entity instanceof ItemEntity)) {
            leftover.discard();
        }
        CampSavedData data = CampSavedData.get(helper.getLevel());
        for (CampRecord other : new ArrayList<>(data.getCamps())) {
            if (name.equals(other.getName()) || gatePos.equals(other.getGatePos())) {
                data.removeCamp(other.getId());
            }
        }
        CampRecord camp = new CampRecord(name, center, radius, null);
        camp.setGatePos(gatePos);
        data.addCamp(camp);
        return camp;
    }

    /** Створка с обеими половинами: тестовая арена не строит лагерь целиком. */
    private static void placeGate(ServerLevel level, BlockPos gatePos, boolean open) {
        placeGate(level, gatePos, open, Direction.NORTH);
    }

    private static void placeGate(ServerLevel level, BlockPos gatePos, boolean open,
                                  Direction facing) {
        level.setBlock(gatePos, Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, facing)
                .setValue(DoorBlock.OPEN, open), 3);
        level.setBlock(gatePos.above(), Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, facing)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER)
                .setValue(DoorBlock.OPEN, open), 3);
    }

    private static boolean gateOpen(ServerLevel level, BlockPos gatePos) {
        BlockState state = level.getBlockState(gatePos);
        if (!(state.getBlock() instanceof DoorBlock)) {
            throw new IllegalStateException("в точке ворот не дверь: " + gatePos);
        }
        return state.getValue(DoorBlock.OPEN);
    }

    private static void expectGate(ServerLevel level, BlockPos pos, long time,
                                   boolean open, String what) {
        level.setDayTime(time);
        CampManager.tickCamps(level);
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof DoorBlock)) {
            throw new IllegalStateException(what + ": в точке ворот не дверь");
        }
        boolean actual = state.getValue(DoorBlock.OPEN);
        if (actual != open) {
            throw new IllegalStateException(what + ": ворота "
                    + (actual ? "открыты" : "закрыты") + ", а должны быть "
                    + (open ? "открыты" : "закрыты"));
        }
    }

    private static boolean isRunning(BaseGuardianEntity guard, Class<? extends Goal> goalType) {
        return guard.goalSelector.getAvailableGoals().stream()
                .anyMatch(wrapped -> wrapped.isRunning() && goalType.isInstance(wrapped.getGoal()));
    }

    @GameTest(template = "empty3x3x3", timeoutTicks = 900, batch = "campScheduleFarm")
    public static void farmer_works_only_by_day(GameTestHelper helper) {
        platform(helper, 4);
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        List<BlockPos> plots = ring(helper, center);
        buildMatureWheat(level, plots);

        List<CampPoi> pois = new ArrayList<>();
        for (int i = 0; i < plots.size(); i++) {
            pois.add(new CampPoi(PLOT_SLOT_PREFIX + i, CampStructurePlacer.FARM_PLOT_TYPE, plots.get(i)));
        }
        CampRecord camp = new CampRecord("gametest_farmer", center, 4, null);
        camp.replacePois(PLOT_SLOT_PREFIX, pois);
        CampSavedData.get(level).addCamp(camp);

        BaseSurvivorNpcEntity farmer = spawnNpc(helper, new BlockPos(0, 1, 0));
        farmer.setCampId(camp.getId());
        farmer.setProfession(SurvivorProfession.FARMER);
        farmer.setWorkPoiPos(center);
        farmer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.WHEAT_SEEDS, 16));

        // День: работа идёт, даже если грядки ждут уборки с самого начала.
        level.setDayTime(DAY_TIME);
        pollUntil(helper, 300, "днём фермер начал работу", () -> {
            level.setDayTime(EVENING_TIME);
            pollUntil(helper, 300, "вечером фермер завершил работу", () -> {
                pollUntil(helper, 100, "вечером грядки не трогают", helper::succeed,
                        () -> requireUntouched(level, plots, "вечером"));
            }, () -> requireWorkGoal(farmer, false));
        }, () -> requireWorkGoal(farmer, true));
    }

    /** Спелая пшеница не тронута: её не сняли и не пересадили. */
    private static void requireUntouched(ServerLevel level, List<BlockPos> plots, String stage) {
        for (BlockPos plot : plots) {
            BlockPos cropPos = plot.above();
            var state = level.getBlockState(cropPos);
            if (!state.is(Blocks.WHEAT) || state.getValue(CropBlock.AGE) != 7) {
                throw new IllegalStateException(stage + ": грядка изменилась: " + cropPos + " " + state);
            }
        }
    }

    private static void requireWorkGoal(BaseSurvivorNpcEntity farmer, boolean expected) {
        FarmerStandWorkGoal goal = workGoal(farmer);
        if (expected && goal == null) {
            throw new IllegalStateException("фермер не начал работу: " + describe(farmer));
        }
        if (!expected && goal != null) {
            throw new IllegalStateException("фермер работает не в своё время: " + describe(farmer));
        }
    }

    private static void requireInCell(BaseGuardianEntity guard, BlockPos postPos, String stage) {
        if (!guard.blockPosition().equals(postPos)) {
            throw new IllegalStateException(stage + ": страж не в клетке поста: "
                    + guard.blockPosition() + " вместо " + postPos + " " + describeGuard(guard));
        }
    }

    private static String describe(BaseSurvivorNpcEntity npc) {
        return "[pos=" + npc.blockPosition() + " pose=" + npc.getPose()
                + " goal=" + (restGoal(npc) == null ? "нет" : "отдых")
                + " work=" + (workGoal(npc) == null ? "нет" : "работа")
                + " time=" + npc.level().getDayTime() % 24000L
                + " phase=" + CampSchedule.of(npc.level()) + "]";
    }

    private static String describeGuard(BaseGuardianEntity guard) {
        GuardPostGoal goal = postGoal(guard);
        StringBuilder goals = new StringBuilder();
        for (WrappedGoal wrapped : guard.goalSelector.getRunningGoals().toList()) {
            if (goals.length() > 0) {
                goals.append(',');
            }
            goals.append(wrapped.getGoal().getClass().getSimpleName());
        }
        return "[pos=" + guard.blockPosition()
                + " goal=" + (goal == null ? "нет" : goal.getPost().getType() + "@"
                + goal.getPost().getPos() + " onPost=" + goal.isAtPost())
                + " goals=" + goals
                + " time=" + guard.level().getDayTime() % 24000L
                + " phase=" + CampSchedule.of(guard.level()) + "]";
    }

    @Nullable
    private static CampRestGoal restGoal(BaseSurvivorEntity npc) {
        for (WrappedGoal wrapped : npc.goalSelector.getRunningGoals().toList()) {
            if (wrapped.getGoal() instanceof CampRestGoal goal) {
                return goal;
            }
        }
        return null;
    }

    @Nullable
    private static FarmerStandWorkGoal workGoal(BaseSurvivorNpcEntity npc) {
        for (WrappedGoal wrapped : npc.goalSelector.getRunningGoals().toList()) {
            if (wrapped.getGoal() instanceof FarmerStandWorkGoal goal) {
                return goal;
            }
        }
        return null;
    }

    @Nullable
    private static GuardPostGoal postGoal(BaseGuardianEntity guard) {
        for (WrappedGoal wrapped : guard.goalSelector.getRunningGoals().toList()) {
            if (wrapped.getGoal() instanceof GuardPostGoal goal) {
                return goal;
            }
        }
        return null;
    }

    private static void platform(GameTestHelper helper, int size) {
        for (int x = 0; x <= size; x++) {
            for (int z = 0; z <= size; z++) {
                helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, 0, z)),
                        Blocks.STONE.defaultBlockState(), 3);
            }
        }
    }

    /** Зрелая пшеница на всех грядках плюс свет: тестовая арена не освещена. */
    private static void buildMatureWheat(ServerLevel level, List<BlockPos> plots) {
        for (BlockPos plot : plots) {
            level.setBlock(plot.above(2), Blocks.LIGHT.defaultBlockState(), 3);
            level.setBlock(plot, Blocks.FARMLAND.defaultBlockState(), 2);
            BlockPos cropPos = plot.above();
            level.getChunkAt(cropPos).setBlockState(cropPos,
                    Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7), false);
        }
    }

    private static List<BlockPos> ring(GameTestHelper helper, BlockPos center) {
        List<BlockPos> plots = new ArrayList<>(8);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                plots.add(center.offset(dx, 0, dz));
            }
        }
        return plots;
    }

    private static BaseSurvivorNpcEntity spawnNpc(GameTestHelper helper, BlockPos localPos) {
        BaseSurvivorNpcEntity npc = EntityType.byString("survivalpoints:base_survivor")
                .map(type -> (BaseSurvivorNpcEntity) type.create(helper.getLevel()))
                .orElseThrow(() -> new IllegalStateException("base_survivor не зарегистрирован"));
        place(helper, npc, localPos);
        return npc;
    }

    private static BaseGuardianEntity spawnGuardian(GameTestHelper helper, BlockPos localPos) {
        BaseGuardianEntity guard = EntityType.byString("survivalpoints:base_guardian")
                .map(type -> (BaseGuardianEntity) type.create(helper.getLevel()))
                .orElseThrow(() -> new IllegalStateException("base_guardian не зарегистрирован"));
        place(helper, guard, localPos);
        return guard;
    }

    /**
     * Спящий житель поворачивается по палатке, а не по yaw.
     *
     * <p>Ванильный рендер берёт направление спящего из {@code getBedOrientation()},
     * поэтому направление сна должно быть задано на сущности и сбрасываться,
     * когда житель встаёт.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100, batch = "tentSleepFacing")
    public static void sleeping_resident_reports_tent_facing(GameTestHelper helper) {
        platform(helper, 5);
        BaseSurvivorNpcEntity npc = spawnNpc(helper, new BlockPos(2, 1, 2));
        try {
            // Forge 1.20.1 в отсутствие кровати возвращает Direction.UP, а не null.
            if (npc.getBedOrientation() != Direction.UP) {
                throw new IllegalStateException("без палатки ожидался UP, а не " + npc.getBedOrientation());
            }
            npc.setPose(Pose.SLEEPING);
            npc.setSleepFacing(Direction.WEST);
            if (npc.getBedOrientation() != Direction.WEST) {
                throw new IllegalStateException("направление сна не задано: " + npc.getBedOrientation());
            }
            npc.setSleepFacing(null);
            if (npc.getBedOrientation() != Direction.UP) {
                throw new IllegalStateException("направление сна не сброшено: " + npc.getBedOrientation());
            }
        } finally {
            npc.discard();
        }
        helper.succeed();
    }

    private static void place(GameTestHelper helper, net.minecraft.world.entity.Entity entity,
                              BlockPos localPos) {
        BlockPos pos = helper.absolutePos(localPos);
        entity.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
        helper.getLevel().addFreshEntity(entity);
    }

    // ==================== вечерний отдых ====================

    /** Не работавший житель тоже отдыхает вечером: отдых не зависит от факта работы. */
    @GameTest(template = "empty3x3x3", timeoutTicks = 700, batch = "campRestUnworked")
    public static void unworked_civilian_rests_in_evening(GameTestHelper helper) {
        platform(helper, 7);
        ServerLevel level = helper.getLevel();
        level.setDayTime(DAY_TIME);
        BlockPos center = helper.absolutePos(new BlockPos(3, 1, 3));
        CampRecord camp = freshCamp(helper, "gametest_rest_unworked", center, 8,
                helper.absolutePos(new BlockPos(0, 1, 0)));
        BaseSurvivorNpcEntity npc = spawnNpc(helper, new BlockPos(1, 1, 1));
        npc.setCampId(camp.getId());
        level.setDayTime(REST_EVENING_TIME);

        restGoalAny(npc).forceMode(CampRestGoal.Mode.WANDER);
        pollUntil(helper, 400, "житель вышел на вечернюю прогулку", () -> {
            level.setDayTime(NIGHT_TIME);
            pollUntil(helper, 350, "житель лёг спать после прогулки", () -> {
                CampManager.removeCamp(level, camp.getId());
                helper.succeed();
            }, () -> {
                if (!restGoalAny(npc).isSleeping()) throw new IllegalStateException(describe(npc));
            });
        }, () -> {
            if (npc.goalSelector.getRunningGoals().noneMatch(g -> g.getGoal() instanceof CampWanderGoal)) {
                throw new IllegalStateException("гол отдыха не запустился: " + describe(npc));
            }
        });
    }

    /** Отработавший житель вечером всё же уходит отдыхать. */
    @GameTest(template = "empty3x3x3", timeoutTicks = 700, batch = "campRestWorked")
    public static void worked_civilian_rests_in_evening(GameTestHelper helper) {
        platform(helper, 7);
        ServerLevel level = helper.getLevel();
        level.setDayTime(DAY_TIME);
        BlockPos center = helper.absolutePos(new BlockPos(3, 1, 3));
        CampRecord camp = freshCamp(helper, "gametest_rest_worked", center, 8,
                helper.absolutePos(new BlockPos(0, 1, 0)));
        BaseSurvivorNpcEntity npc = spawnNpc(helper, new BlockPos(1, 1, 1));
        npc.setCampId(camp.getId());
        npc.markWorkToday(level);
        restGoalAny(npc).forceMode(CampRestGoal.Mode.TENT);
        level.setDayTime(REST_EVENING_TIME);

        pollUntil(helper, 400, "отработавший житель ушёл отдыхать", () -> { CampManager.removeCamp(level, camp.getId()); helper.succeed(); }, () -> {
            if (restGoal(npc) == null) {
                throw new IllegalStateException("гол отдыха не запустился: " + describe(npc));
            }
        });
    }

    @GameTest(template = "empty3x3x3", timeoutTicks = 750, batch = "campCivilianFireSleep")
    public static void civilian_leaves_fire_to_sleep_at_night(GameTestHelper helper) {
        platform(helper, 8);
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(4, 1, 4));
        CampRecord camp = freshCamp(helper, "gametest_civilian_fire", center, 8,
                helper.absolutePos(new BlockPos(0, 1, 0)));
        level.setBlock(center, Blocks.CAMPFIRE.defaultBlockState(), 3);
        BaseSurvivorNpcEntity npc = spawnNpc(helper, new BlockPos(2, 1, 2));
        npc.setCampId(camp.getId());
        CampRestGoal rest = restGoalAny(npc);
        rest.forceMode(CampRestGoal.Mode.CAMPFIRE);
        level.setDayTime(REST_EVENING_TIME);
        pollUntil(helper, 300, "житель сел у костра", () -> {
            level.setDayTime(NIGHT_TIME);
            pollUntil(helper, 350, "житель ушёл спать от костра", () -> {
                CampManager.removeCamp(level, camp.getId());
                helper.succeed();
            }, () -> {
                if (!rest.isSleeping() || rest.isRestSitting()) throw new IllegalStateException(describe(npc));
            });
        }, () -> {
            if (!rest.isRestSitting() || npc.getPose() != Pose.SITTING) throw new IllegalStateException(describe(npc));
        });
    }

    /** Выбор «у костра»: страж сидит рядом и смотрит на огонь. */
    @GameTest(template = "empty3x3x3", timeoutTicks = 700, batch = "campRestFire")
    public static void guard_rest_by_fire_sits_and_looks_at_fire(GameTestHelper helper) {
        platform(helper, 8);
        ServerLevel level = helper.getLevel();
        level.setDayTime(DAY_TIME);
        BlockPos center = helper.absolutePos(new BlockPos(4, 1, 4));
        CampRecord camp = freshCamp(helper, "gametest_rest_fire", center, 8,
                helper.absolutePos(new BlockPos(0, 1, 0)));
        BlockPos fire = helper.absolutePos(new BlockPos(4, 1, 4));
        level.setBlock(fire, Blocks.CAMPFIRE.defaultBlockState(), 3);

        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(2, 1, 2));
        guard.setCampId(camp.getId());
        CampRestGoal goal = restGoalAny(guard);
        if (goal == null) {
            throw new IllegalStateException("CampRestGoal не зарегистрирован у стража");
        }
        goal.forceMode(CampRestGoal.Mode.CAMPFIRE);
        level.setDayTime(REST_EVENING_TIME);

        pollUntil(helper, 400, "страж сел у костра", () -> { CampManager.removeCamp(level, camp.getId()); helper.succeed(); }, () -> {
            if (!goal.isRestSitting() || guard.getPose() != Pose.SITTING) {
                throw new IllegalStateException("страж не сидит: " + describeGuard(guard));
            }
            if (!fire.equals(goal.getFirePos())) {
                throw new IllegalStateException("страж сел не у костра лагеря: " + goal.getFirePos());
            }
            if (!NpcLookHelper.isFacingBlock(guard, fire, 45.0F)) {
                throw new IllegalStateException("страж не смотрит на костёр: " + describeGuard(guard));
            }
            if (!guard.isWeaponHolstered()) {
                throw new IllegalStateException("оружие не убрано у костра");
            }
        });
    }

    /** Выбор «поспать»: страж ложится в палатке вечером и встаёт утром. */
    @GameTest(template = "empty3x3x3", timeoutTicks = 700, batch = "campRestSleep")
    public static void guard_rest_sleeps_when_chosen(GameTestHelper helper) {
        platform(helper, 7);
        ServerLevel level = helper.getLevel();
        level.setDayTime(DAY_TIME);
        BlockPos center = helper.absolutePos(new BlockPos(3, 1, 3));
        CampRecord camp = freshCamp(helper, "gametest_rest_sleep", center, 8,
                helper.absolutePos(new BlockPos(0, 1, 0)));
        BlockPos tent = helper.absolutePos(new BlockPos(5, 1, 3));
        level.setBlock(tent, ModBlocks.TENT_BLACK.get().defaultBlockState()
                .setValue(TentBlock.FACING, Direction.NORTH), 3);
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(1, 1, 1));
        guard.setCampId(camp.getId());
        CampTents.assign(level, camp, guard.getIdentityId());
        CampRestGoal goal = restGoalAny(guard);
        if (goal == null) {
            throw new IllegalStateException("CampRestGoal не зарегистрирован у стража");
        }
        goal.forceMode(CampRestGoal.Mode.TENT);
        level.setDayTime(REST_EVENING_TIME);

        pollUntil(helper, 250, "страж лёг спать вечером", () -> {
            level.setDayTime(DAY_TIME);
            pollUntil(helper, 180, "страж встал утром", () -> { CampManager.removeCamp(level, camp.getId()); helper.succeed(); }, () -> {
                if (guard.getPose() == Pose.SLEEPING || guard.noPhysics) {
                    throw new IllegalStateException("страж не проснулся: " + describeGuard(guard));
                }
                if (guard.isWeaponHolstered()) {
                    throw new IllegalStateException("оружие осталось убранным после пробуждения");
                }
            });
        }, () -> {
            if (guard.getPose() != Pose.SLEEPING || goal.getMode() != CampRestGoal.Mode.TENT) {
                throw new IllegalStateException("страж не спит: " + describeGuard(guard));
            }
            if (!guard.isWeaponHolstered()) {
                throw new IllegalStateException("оружие не убрано перед сном");
            }
            if (!tent.equals(CampTents.tentFor(level, camp, guard.getIdentityId()))) {
                throw new IllegalStateException("стражу не назначена тестовая палатка");
            }
        });
    }

    /** Выбор «блуждать»: страж гуляет по двору под управлением CampRestGoal. */
    @GameTest(template = "empty3x3x3", timeoutTicks = 700, batch = "campRestWander")
    public static void guard_rest_wander_skips_post(GameTestHelper helper) {
        platform(helper, 7);
        ServerLevel level = helper.getLevel();
        level.setDayTime(DAY_TIME);
        BlockPos center = helper.absolutePos(new BlockPos(3, 1, 3));
        CampRecord camp = freshCamp(helper, "gametest_rest_wander", center, 8,
                helper.absolutePos(new BlockPos(0, 1, 0)));
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(1, 1, 1));
        guard.setCampId(camp.getId());
        CampRestGoal goal = restGoalAny(guard);
        if (goal == null) {
            throw new IllegalStateException("CampRestGoal не зарегистрирован у стража");
        }
        goal.forceMode(CampRestGoal.Mode.WANDER);
        level.setDayTime(REST_EVENING_TIME);

        pollUntil(helper, 400, "страж гуляет вместо поста", () -> {
            level.setDayTime(NIGHT_TIME);
            pollUntil(helper, 100, "вечерняя прогулка завершилась к ночи", () -> {
                CampManager.removeCamp(level, camp.getId());
                helper.succeed();
            }, () -> {
                if (guard.isWeaponHolstered() || !guard.getBackWeapon().isEmpty()
                        || !guard.getMainHandItem().is(Items.CROSSBOW)) {
                    throw new IllegalStateException("оружие не вернулось после вечерней прогулки");
                }
                for (WrappedGoal wrapped : guard.goalSelector.getRunningGoals().toList()) {
                    if (wrapped.getGoal() instanceof CampWanderGoal) {
                        throw new IllegalStateException("вечерняя прогулка продолжается ночью");
                    }
                }
            });
        }, () -> {
            if (goal.getMode() != CampRestGoal.Mode.WANDER) {
                throw new IllegalStateException("выбор прогулки сбился");
            }
            if (postGoal(guard) != null) {
                throw new IllegalStateException("страж всё равно пошёл на пост: "
                        + describeGuard(guard));
            }
            if (guard.getPose() == Pose.SLEEPING || guard.getPose() == Pose.SITTING) {
                throw new IllegalStateException("страж не гуляет: " + describeGuard(guard));
            }
            boolean wandering = false;
            for (WrappedGoal wrapped : guard.goalSelector.getRunningGoals().toList()) {
                if (wrapped.getGoal() instanceof CampWanderGoal) {
                    wandering = true;
                }
            }
            if (!wandering) {
                throw new IllegalStateException("прогулка стража не запустилась: "
                        + describeGuard(guard));
            }
            if (!guard.isWeaponHolstered() || !guard.getBackWeapon().is(Items.CROSSBOW)
                    || !guard.getMainHandItem().isEmpty()) {
                throw new IllegalStateException("оружие не убрано во время прогулки");
            }
        });
    }

    /** Найти гол отдыха среди всех goals, включая неактивный. */
    @Nullable
    private static CampRestGoal restGoalAny(BaseSurvivorEntity npc) {
        for (WrappedGoal wrapped : npc.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof CampRestGoal goal) {
                return goal;
            }
        }
        return null;
    }

    private static double horizontalSqr(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }

    /**
     * Повторяет условие раз в тик, пока оно не выполнится, и падает с последней
     * причиной, если бюджет тиков исчерпан.
     */
    private static void pollUntil(GameTestHelper helper, int leftTicks, String what,
                                  Runnable onSuccess, Runnable assertion) {
        String problem;
        try {
            assertion.run();
            problem = null;
        } catch (RuntimeException e) {
            problem = String.valueOf(e.getMessage());
        }
        if (problem == null) {
            onSuccess.run();
            return;
        }
        if (leftTicks <= 0) {
            helper.fail(what + ": не выполнено за отведённые тики, последнее: " + problem);
            return;
        }
        helper.runAfterDelay(1, () -> pollUntil(helper, leftTicks - 1, what, onSuccess, assertion));
    }
}
