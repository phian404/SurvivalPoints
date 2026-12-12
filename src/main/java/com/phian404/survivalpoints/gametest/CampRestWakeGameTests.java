package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSavedData;
import com.phian404.survivalpoints.entity.BaseSurvivorNpcEntity;
import com.phian404.survivalpoints.entity.ai.CampRestGoal;
import net.minecraft.core.BlockPos;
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
import java.util.Collections;
import java.util.List;

/** Проверки индивидуального пробуждения жителей лагеря. */
@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class CampRestWakeGameTests {

    private static final long NIGHT_TIME = 14000L;
    private static final int NPC_COUNT = 8;

    @GameTest(template = "empty3x3x3", timeoutTicks = 900, batch = "campRestWakeStagger")
    public static void civilians_wake_staggered_within_fifteen_minutes(GameTestHelper helper) {
        platform(helper, 10);
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(5, 1, 5));
        CampRecord camp = new CampRecord("gametest_wake_stagger", center, 8, null);
        CampSavedData.get(level).addCamp(camp);

        List<BaseSurvivorNpcEntity> npcs = new ArrayList<>();
        for (int i = 0; i < NPC_COUNT; i++) {
            BaseSurvivorNpcEntity npc = EntityType.byString("survivalpoints:base_survivor")
                    .map(type -> (BaseSurvivorNpcEntity) type.create(level))
                    .orElseThrow(() -> new IllegalStateException("base_survivor не зарегистрирован"));
            BlockPos spawn = helper.absolutePos(new BlockPos(1 + (i % 4) * 2, 1, 1 + (i / 4) * 3));
            npc.moveTo(spawn.getX() + 0.5D, spawn.getY(), spawn.getZ() + 0.5D);
            npc.setCampId(camp.getId());
            level.addFreshEntity(npc);
            npcs.add(npc);
        }

        level.setDayTime(NIGHT_TIME);
        pollUntil(helper, 500, "все жители легли спать", () -> {
            List<Integer> delays = new ArrayList<>();
            for (BaseSurvivorNpcEntity npc : npcs) {
                CampRestGoal goal = restGoal(npc);
                if (goal == null) {
                    throw new IllegalStateException("у спящего жителя нет активного CampRestGoal");
                }
                delays.add(goal.getWakeDelayTicks());
            }
            Collections.sort(delays);
            int minDelay = delays.get(0);
            int maxDelay = delays.get(delays.size() - 1);
            if (maxDelay - minDelay < 3) {
                throw new IllegalStateException("задержки пробуждения не разнесены: " + delays);
            }

            // Проверяем середину диапазона: ранние жители уже встали,
            // а хотя бы один с максимальной задержкой ещё спит.
            level.setDayTime(minDelay);
            helper.runAfterDelay(2, () -> {
                int awake = 0;
                int sleeping = 0;
                for (BaseSurvivorNpcEntity npc : npcs) {
                    if (npc.getPose() == Pose.SLEEPING) {
                        sleeping++;
                    } else {
                        awake++;
                    }
                }
                if (awake == 0 || sleeping == 0) {
                    CampManager.removeCamp(level, camp.getId());
                    helper.fail("пробуждение не распределено: awake=" + awake + ", sleeping=" + sleeping
                            + ", delays=" + delays);
                    return;
                }

                // После максимальной задержки должны проснуться все.
                level.setDayTime(maxDelay);
                helper.runAfterDelay(2, () -> {
                    for (BaseSurvivorNpcEntity npc : npcs) {
                        if (npc.getPose() == Pose.SLEEPING) {
                            CampManager.removeCamp(level, camp.getId());
                            helper.fail("житель не проснулся за 15 игровых минут: " + npc.blockPosition());
                            return;
                        }
                    }
                    CampManager.removeCamp(level, camp.getId());
                    helper.succeed();
                });
            });
        }, () -> {
            for (BaseSurvivorNpcEntity npc : npcs) {
                if (npc.getPose() != Pose.SLEEPING) {
                    throw new IllegalStateException("житель ещё не спит: " + npc.blockPosition()
                            + " pose=" + npc.getPose());
                }
            }
        });
    }

    private static CampRestGoal restGoal(BaseSurvivorNpcEntity npc) {
        for (WrappedGoal wrapped : npc.goalSelector.getRunningGoals().toList()) {
            if (wrapped.getGoal() instanceof CampRestGoal goal) {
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
