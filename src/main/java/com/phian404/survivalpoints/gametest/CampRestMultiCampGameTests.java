package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.CampTents;
import com.phian404.survivalpoints.camp.block.TentBlock;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSavedData;
import com.phian404.survivalpoints.camp.model.CampSchedule;
import com.phian404.survivalpoints.entity.BaseSurvivorNpcEntity;
import com.phian404.survivalpoints.entity.ai.CampRestGoal;
import com.phian404.survivalpoints.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

/**
 * Регрессия перехода вечернего отдыха в ночной сон сразу для нескольких лагерей.
 *
 * <p>Проверяет именно работающий GoalSelector: NPC сначала запускают вечерний
 * отдых в палатках, затем с наступлением ночи все должны спать.
 * Это не подменяется прямым вызовом canUse() или rest().
 */
@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public final class CampRestMultiCampGameTests {

    private static final long DAY_TIME = 1000L;
    private static final long EVENING_TIME = 12500L;
    private static final long NIGHT_TIME = 14000L;

    private CampRestMultiCampGameTests() {
    }

    @GameTest(template = "empty3x3x3", timeoutTicks = 500, batch = "campSleepMultiCampTransition")
    public static void civilians_in_multiple_camps_sleep_after_evening_transition(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int x = 0; x <= 26; x++) {
            for (int z = 0; z <= 9; z++) {
                level.setBlock(helper.absolutePos(new BlockPos(x, 0, z)),
                        Blocks.STONE.defaultBlockState(), 3);
                for (int y = 1; y <= 3; y++) {
                    level.setBlock(helper.absolutePos(new BlockPos(x, y, z)),
                            Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }

        CampSavedData saved = CampSavedData.get(level);
        String[] names = {"gametest_multi_sleep_a", "gametest_multi_sleep_b", "gametest_multi_sleep_c"};
        BlockPos[] localCenters = {
                new BlockPos(4, 1, 4), new BlockPos(13, 1, 4), new BlockPos(22, 1, 4)
        };
        List<CampRecord> camps = new ArrayList<>();
        List<BaseSurvivorNpcEntity> residents = new ArrayList<>();

        level.setDayTime(DAY_TIME);
        for (int i = 0; i < names.length; i++) {
            for (CampRecord old : new ArrayList<>(saved.getCamps())) {
                if (names[i].equals(old.getName())) {
                    CampManager.removeCamp(level, old.getId());
                }
            }
            BlockPos center = helper.absolutePos(localCenters[i]);
            CampRecord camp = new CampRecord(names[i], center, 3, null);
            saved.addCamp(camp);
            camps.add(camp);

            // Два жителя на лагерь и две настоящие BlockEntity палаток:
            // проверяем не только несколько CampRecord, но и совместное
            // использование одного CampRecord несколькими NPC.
            BlockPos[] tents = {center.offset(-2, 0, 0), center.offset(2, 0, 0)};
            for (BlockPos tent : tents) {
                level.setBlock(tent, ModBlocks.TENT_BLACK.get().defaultBlockState()
                        .setValue(TentBlock.FACING, Direction.NORTH), 3);
            }

            for (int residentIndex = 0; residentIndex < 2; residentIndex++) {
                BaseSurvivorNpcEntity npc = EntityType.byString("survivalpoints:base_survivor")
                        .map(type -> (BaseSurvivorNpcEntity) type.create(level))
                        .orElseThrow(() -> new IllegalStateException("base_survivor не зарегистрирован"));
                BlockPos spawn = center.offset(residentIndex == 0 ? -1 : 1, 0, 1);
                npc.moveTo(spawn.getX() + 0.5D, spawn.getY(), spawn.getZ() + 0.5D);
                if (!level.addFreshEntity(npc)) {
                    throw new IllegalStateException("не удалось добавить NPC лагеря " + names[i]);
                }
                npc.setCampId(camp.getId());
                CampTents.assign(level, camp, npc.getIdentityId());
                if (CampTents.tentFor(level, camp, npc.getIdentityId()) == null) {
                    throw new IllegalStateException("палатка не назначена жителю лагеря " + names[i]);
                }
                // Этот сценарий проверяет переход уже активного отдыха в ночной сон.
                for (var wrapped : npc.goalSelector.getAvailableGoals()) {
                    if (wrapped.getGoal() instanceof CampRestGoal rest) rest.forceMode(CampRestGoal.Mode.TENT);
                }
                residents.add(npc);
            }
        }

        level.setDayTime(EVENING_TIME);
        pollUntil(helper, 80, "все жители начали вечерний отдых", () -> {
            // Важно: это переход уже работающего вечернего Goal, а не запуск сразу ночью.
            level.setDayTime(NIGHT_TIME);
            pollUntil(helper, 180, "все жители трёх лагерей легли спать", () -> {
                for (CampRecord camp : camps) {
                    CampManager.removeCamp(level, camp.getId());
                }
                helper.succeed();
            }, () -> {
                for (int i = 0; i < residents.size(); i++) {
                    BaseSurvivorNpcEntity npc = residents.get(i);
                    CampRestGoal goal = runningRestGoal(npc);
                    int campIndex = i / 2;
                    if (npc.getPose() != Pose.SLEEPING || goal == null || !goal.isSleeping()) {
                        throw new IllegalStateException("лагерь " + names[campIndex]
                                + " не перевёл жителя " + i + " ко сну: "
                                + describe(npc) + " camp=" + npc.getCampId()
                                + " expectedCamp=" + camps.get(campIndex).getId());
                    }
                }
            });
        }, () -> {
            for (int i = 0; i < residents.size(); i++) {
                BaseSurvivorNpcEntity npc = residents.get(i);
                if (runningRestGoal(npc) == null) {
                    throw new IllegalStateException("вечерний отдых не запущен для "
                            + names[i / 2] + ", resident=" + i + ": " + describe(npc));
                }
            }
        });
    }

    private static void pollUntil(GameTestHelper helper, int remaining, String stage,
                                  Runnable success, Runnable assertion) {
        String problem;
        try {
            assertion.run();
            problem = null;
        } catch (RuntimeException exception) {
            problem = String.valueOf(exception.getMessage());
        }
        if (problem == null) {
            success.run();
            return;
        }
        if (remaining <= 0) {
            helper.fail(stage + ": " + problem);
            return;
        }
        helper.runAfterDelay(1, () -> pollUntil(helper, remaining - 1, stage, success, assertion));
    }

    private static CampRestGoal runningRestGoal(BaseSurvivorNpcEntity npc) {
        for (WrappedGoal wrapped : npc.goalSelector.getRunningGoals().toList()) {
            if (wrapped.getGoal() instanceof CampRestGoal goal) {
                return goal;
            }
        }
        return null;
    }

    private static String describe(BaseSurvivorNpcEntity npc) {
        StringBuilder running = new StringBuilder();
        for (WrappedGoal wrapped : npc.goalSelector.getRunningGoals().toList()) {
            if (running.length() > 0) {
                running.append(',');
            }
            running.append(wrapped.getGoal().getClass().getSimpleName());
        }
        CampRestGoal rest = runningRestGoal(npc);
        return "[pos=" + npc.blockPosition()
                + " pose=" + npc.getPose()
                + " time=" + npc.level().getDayTime() % CampSchedule.DAY_LENGTH
                + " phase=" + CampSchedule.of(npc.level())
                + " rest=" + (rest == null ? "inactive" : "active spot=" + rest.getSpot()
                + " sleeping=" + rest.isSleeping())
                + " runningGoals=" + running + "]";
    }
}
