package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.config.GuardianTuning;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.rules.GuardianLaneRules;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

/**
 * GameTest-сценарии линии огня: союзник на линии и выбор стороны шага.
 *
 * <p>Сцена не ставит блоков: фигуры висят в воздухе без гравитации, поэтому
 * сценарий ничего не пачкает в общей области и проверяет только геометрию
 * настоящих {@code AABB}. Метка — зомби: он выше свиньи, и линия прицела
 * проходит через его габарит, а не над ним.
 *
 * <p>Список созданных сущностей у каждого сценария свой: GameTest может гонять
 * сцены параллельно, и общий статический список давал бы одной сцене удалять
 * фигуры другой.
 */
@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class GuardianLaneGameTests {

    /** Пауза, за которую спавн попадает в секции уровня. */
    private static final int SETTLE_TICKS = 5;

    /**
     * Союзник, стоящий ровно между стражем и целью, перекрывает линию,
     * а сдвинутый в сторону — перестаёт.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 200)
    public static void ally_between_guard_and_target_blocks_lane(GameTestHelper helper) {
        List<Entity> spawned = new ArrayList<>();
        BaseGuardianEntity guard = spawnGuardian(helper, spawned, 0);
        Zombie target = spawnMarker(helper, spawned, 8, 0);
        BaseGuardianEntity ally = spawnGuardian(helper, spawned, 4);

        helper.runAfterDelay(SETTLE_TICKS, () -> {
            if (!guard.isShotLaneBlockedByAlly(target)) {
                finish(helper, spawned, "союзник прямо на линии не считается перекрытием");
                return;
            }

            ally.moveTo(ally.getX(), ally.getY(), ally.getZ() + 6.0D);
            if (guard.isShotLaneBlockedByAlly(target)) {
                finish(helper, spawned, "союзник в стороне всё ещё держит линию");
                return;
            }
            finish(helper, spawned, null);
        });
    }

    /**
     * Когда свободна только одна сторона, страж выбирает именно её.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 200)
    public static void lane_side_is_chosen_where_the_way_is_clear(GameTestHelper helper) {
        List<Entity> spawned = new ArrayList<>();
        BaseGuardianEntity guard = spawnGuardian(helper, spawned, 0);
        Zombie target = spawnMarker(helper, spawned, 8, 0);

        // Помеха стоит на линии правого кандидата (середина пути — Z0 + 0.8).
        BaseGuardianEntity blocker = spawnGuardian(helper, spawned, 4);
        blocker.moveTo(blocker.getX(), blocker.getY(), guard.getZ() + 0.8D);

        helper.runAfterDelay(SETTLE_TICKS, () -> {
            GuardianLaneRules.Side side = guard.chooseLaneSide(target);
            if (side != GuardianLaneRules.Side.LEFT) {
                finish(helper, spawned, "свободна левая сторона, а выбран " + side);
                return;
            }

            blocker.moveTo(blocker.getX(), blocker.getY(), guard.getZ() - 0.8D);
            side = guard.chooseLaneSide(target);
            if (side != GuardianLaneRules.Side.RIGHT) {
                finish(helper, spawned, "свободна правая сторона, а выбран " + side);
                return;
            }
            finish(helper, spawned, null);
        });
    }

    /**
     * Стороны перекрыты одинаково — шаг не делается.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 200)
    public static void lane_step_is_skipped_when_neither_side_is_clear(GameTestHelper helper) {
        List<Entity> spawned = new ArrayList<>();
        BaseGuardianEntity guard = spawnGuardian(helper, spawned, 0);
        Zombie target = spawnMarker(helper, spawned, 8, 0);

        BaseGuardianEntity right = spawnGuardian(helper, spawned, 4);
        right.moveTo(right.getX(), right.getY(), guard.getZ() + 0.8D);
        BaseGuardianEntity left = spawnGuardian(helper, spawned, 4);
        left.moveTo(left.getX(), left.getY(), guard.getZ() - 0.8D);

        helper.runAfterDelay(SETTLE_TICKS, () -> {
            GuardianLaneRules.Side side = guard.chooseLaneSide(target);
            if (side != GuardianLaneRules.Side.NONE) {
                finish(helper, spawned, "при перекрытых сторонах выбран шаг " + side);
                return;
            }
            finish(helper, spawned, null);
        });
    }

    /**
     * Союзник стоит ровно перед стволом: линия перекрыта, но обе боковые точки
     * свободны. Страж обязан шагнуть, а не замирать без выстрела — регресс,
     * в котором правило возвращало {@code NONE} и страж стоял за спиной союзника.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 200)
    public static void lane_step_happens_when_both_sides_are_clear(GameTestHelper helper) {
        List<Entity> spawned = new ArrayList<>();
        BaseGuardianEntity guard = spawnGuardian(helper, spawned, 0);
        Zombie target = spawnMarker(helper, spawned, 8, 0);
        spawnGuardian(helper, spawned, 4);

        helper.runAfterDelay(SETTLE_TICKS, () -> {
            if (!guard.isShotLaneBlockedByAlly(target)) {
                finish(helper, spawned, "союзник прямо перед стволом не держит линию");
                return;
            }

            GuardianLaneRules.Side side = guard.chooseLaneSide(target);
            if (side == GuardianLaneRules.Side.NONE) {
                finish(helper, spawned, "обе боковые точки свободны, а шаг не выбран");
                return;
            }

            double step = side == GuardianLaneRules.Side.RIGHT
                    ? GuardianTuning.ALLY_LANE_STEP_BLOCKS
                    : -GuardianTuning.ALLY_LANE_STEP_BLOCKS;
            guard.moveTo(guard.getX(), guard.getY(), guard.getZ() + step);
            if (guard.isShotLaneBlockedByAlly(target)) {
                finish(helper, spawned, "шаг " + side + " не освободил линию огня");
                return;
            }
            finish(helper, spawned, null);
        });
    }

    /**
     * Боковой шаг идёт прямой линией в мире и ровно в выбранную сторону.
     *
     * <p>Раньше шаг считался относительно курса тела, а тело в бою доворачивается
     * на цель: вместо ухода в сторону страж описывал четверть круга.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 200)
    public static void lane_step_goes_sideways_and_clears_the_line(GameTestHelper helper) {
        List<Entity> spawned = new ArrayList<>();
        BaseGuardianEntity guard = spawnGuardian(helper, spawned, 0, false);
        // Цели стража здесь не нужны: сцена проверяет только сам шаг.
        guard.goalSelector.removeAllGoals(goal -> true);
        guard.targetSelector.removeAllGoals(goal -> true);
        Zombie target = spawnMarker(helper, spawned, 10, 0);
        spawnGuardian(helper, spawned, 4);
        ensureFloor(helper, guard);

        double startX = guard.getX();
        double startZ = guard.getZ();
        // Направление «вправо» от линии на цель, посчитанное здесь независимо.
        double dx = target.getX() - startX;
        double dz = target.getZ() - startZ;
        double len = Math.sqrt(dx * dx + dz * dz);
        double rightX = -dz / len;
        double rightZ = dx / len;

        // Регистрации в тик-карту GameTest делаем только здесь: добавление
        // колбэков изнутри отложенного колбэка роняет фреймворк (NPE в
        // GameTestInfo.tickInternal на итерации по карте).
        GuardianLaneRules.Side[] started = {GuardianLaneRules.Side.NONE};
        int[] elapsed = {0};

        helper.onEachTick(() -> {
            if (started[0] == GuardianLaneRules.Side.NONE || elapsed[0] >= 30) {
                return;
            }
            elapsed[0]++;
            guard.stepAsideOfTarget(target, started[0],
                    GuardianTuning.ALLY_LANE_STEP_SPEED);
        });

        helper.runAfterDelay(SETTLE_TICKS, () -> started[0] = guard.startLaneStep(target));

        helper.runAfterDelay(SETTLE_TICKS + 40, () -> {
            if (started[0] == GuardianLaneRules.Side.NONE) {
                finish(helper, spawned, "союзник на линии, а сторона не выбрана"
                        + " | sideRule=" + guard.chooseLaneSide(target)
                        + " | feet=" + guard.blockPosition());
                return;
            }
            double moveX = guard.getX() - startX;
            double moveZ = guard.getZ() - startZ;
            double distance = Math.sqrt(moveX * moveX + moveZ * moveZ);
            if (distance < 0.4D) {
                finish(helper, spawned, "шага нет: смещение " + distance);
                return;
            }
            double sideX = started[0] == GuardianLaneRules.Side.RIGHT ? rightX : -rightX;
            double sideZ = started[0] == GuardianLaneRules.Side.RIGHT ? rightZ : -rightZ;
            double along = (moveX * sideX + moveZ * sideZ) / distance;
            if (along < 0.85D) {
                finish(helper, spawned, "шаг ушёл не в выбранную сторону: cos=" + along);
                return;
            }
            if (guard.isShotLaneBlockedByAlly(target)) {
                finish(helper, spawned, "после шага линия всё ещё перекрыта");
                return;
            }
            finish(helper, spawned, null);
        });
    }

    /**
     * Забор поперёк стороны шага: страж выбирает другую сторону или ждёт,
     * но не толкается в забор.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 200)
    public static void lane_step_does_not_push_into_a_fence(GameTestHelper helper) {
        List<Entity> spawned = new ArrayList<>();
        BaseGuardianEntity guard = spawnGuardian(helper, spawned, 0, false);
        guard.goalSelector.removeAllGoals(goal -> true);
        guard.targetSelector.removeAllGoals(goal -> true);
        Zombie target = spawnMarker(helper, spawned, 10, 0);
        spawnGuardian(helper, spawned, 4);
        ensureFloor(helper, guard);

        BlockPos feet = guard.blockPosition();
        // Стена справа вплотную к стражу: шагнуть туда нельзя.
        for (int dy = 0; dy < 2; dy++) {
            for (int dz = 1; dz <= 2; dz++) {
                helper.getLevel().setBlockAndUpdate(
                        feet.offset(0, dy, dz), Blocks.OAK_FENCE.defaultBlockState());
            }
        }

        double startX = guard.getX();
        double startZ = guard.getZ();
        double fenceEdge = feet.getZ() + 1.0D;
        GuardianLaneRules.Side[] started = {GuardianLaneRules.Side.NONE};
        int[] elapsed = {0};

        helper.onEachTick(() -> {
            if (started[0] == GuardianLaneRules.Side.NONE || elapsed[0] >= 30) {
                return;
            }
            elapsed[0]++;
            guard.stepAsideOfTarget(target, started[0],
                    GuardianTuning.ALLY_LANE_STEP_SPEED);
        });

        helper.runAfterDelay(SETTLE_TICKS, () -> started[0] = guard.startLaneStep(target));

        helper.runAfterDelay(SETTLE_TICKS + 30, () -> {
            if (started[0] == GuardianLaneRules.Side.RIGHT) {
                finish(helper, spawned, "выбрана сторона, упёртая в забор");
                return;
            }
            if (guard.getZ() + 0.3D > fenceEdge) {
                finish(helper, spawned, "страж вошёл в забор: z=" + guard.getZ());
                return;
            }
            if (started[0] == GuardianLaneRules.Side.LEFT) {
                double moveX = guard.getX() - startX;
                double moveZ = guard.getZ() - startZ;
                if (Math.sqrt(moveX * moveX + moveZ * moveZ) < 0.4D) {
                    finish(helper, spawned, "свободная сторона есть, но шага нет");
                    return;
                }
            }
            finish(helper, spawned, null);
        });
    }

    private static void finish(GameTestHelper helper, List<Entity> spawned, String failure) {
        for (Entity entity : spawned) {
            entity.discard();
        }
        spawned.clear();
        if (failure == null) {
            helper.succeed();
        } else {
            helper.fail(failure);
        }
    }

    private static BaseGuardianEntity spawnGuardian(GameTestHelper helper, List<Entity> spawned,
                                                    int offsetX) {
        return spawnGuardian(helper, spawned, offsetX, true);
    }

    /**
     * Пол под кандидатами шага.
     *
     * <p>Шаблон 3×3 мал: точка в 1.6 блока вбок выходит за площадку, а на
     * пустоте pathfinder не строит маршрут. Сцена сама стелет камень.
     */
    private static void ensureFloor(GameTestHelper helper, BaseGuardianEntity guard) {
        BlockPos feet = guard.blockPosition();
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                helper.getLevel().setBlockAndUpdate(feet.offset(dx, -1, dz),
                        Blocks.STONE.defaultBlockState());
            }
        }
    }

    private static BaseGuardianEntity spawnGuardian(GameTestHelper helper, List<Entity> spawned,
                                                    int offsetX, boolean noAi) {
        BaseGuardianEntity guard = EntityType.byString("survivalpoints:base_guardian")
                .map(type -> (BaseGuardianEntity) type.create(helper.getLevel()))
                .orElseThrow(() -> new IllegalStateException("base_guardian не зарегистрирован"));
        BlockPos origin = helper.absolutePos(new BlockPos(1, 1, 1));
        // Фигура должна стоять на грунте: pathfinder не строит маршрут от
        // висящего в воздухе моба (в шаблоне пол ниже точки спавна).
        while (origin.getY() > helper.getLevel().getMinBuildHeight()
                && helper.getLevel().getBlockState(origin.below()).isAir()) {
            origin = origin.below();
        }
        guard.moveTo(origin.getX() + 0.5D + offsetX, origin.getY(), origin.getZ() + 0.5D);
        guard.setNoAi(noAi);
        guard.setNoGravity(true);
        helper.getLevel().addFreshEntity(guard);
        spawned.add(guard);
        return guard;
    }

    private static Zombie spawnMarker(GameTestHelper helper, List<Entity> spawned,
                                      int offsetX, int offsetZ) {
        Zombie marker = EntityType.ZOMBIE.create(helper.getLevel());
        if (marker == null) {
            throw new IllegalStateException("не удалось создать метку линии огня");
        }
        BlockPos origin = helper.absolutePos(new BlockPos(1, 1, 1));
        marker.moveTo(origin.getX() + 0.5D + offsetX, origin.getY(),
                origin.getZ() + 0.5D + offsetZ);
        marker.setNoAi(true);
        marker.setNoGravity(true);
        helper.getLevel().addFreshEntity(marker);
        spawned.add(marker);
        return marker;
    }
}
