package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.entity.BaseSurvivorEntity;
import com.phian404.survivalpoints.entity.BaseSurvivorNpcEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * GameTest-сценарии собственного ведения взгляда NPC.
 *
 * <p>Взгляд намеренно не отдан ванильному {@code LookControl}: тот живёт два
 * тика, обнуляет наклон за один тик и не связан с тиком AI-цели, из-за чего
 * голова дёргалась. Здесь проверяется главное свойство этого механизма —
 * голова идёт к точке шагом не больше {@code GAZE_STEP} и так же плавно
 * возвращается, когда взгляд отпускают.
 */
@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class NpcGazeGameTests {

    /** Максимальный шаг головы за тик (GAZE_STEP) плюс запас на округление. */
    private static final float STEP_LIMIT = 10.5F;

    /**
     * Взгляд на точку: голова доходит до направления шагом не больше 10° за тик,
     * без рывков на всём пути.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 200)
    public static void gaze_turns_head_without_jumps(GameTestHelper helper) {
        platform(helper);
        BaseSurvivorNpcEntity npc = spawnNpc(helper, 2, 1, 2);
        // Ставим сущность лицом на +z (yaw 0), чтобы цель сзади требовала
        // заметного поворота, а не пары градусов.
        npc.setYRot(0.0F);
        npc.setYBodyRot(0.0F);
        npc.setYHeadRot(0.0F);
        npc.setXRot(0.0F);

        BlockPos point = helper.absolutePos(new BlockPos(2, 1, 0));
        npc.aimGaze(point.getX() + 0.5D, point.getY() + 1.0D, point.getZ() + 0.5D);

        pollGaze(helper, 60, "взгляд дошёл до точки", npc, new float[]{0.0F, 0.0F},
                () -> {
                    float delta = Mth.wrapDegrees(180.0F - npc.getYHeadRot());
                    return Math.abs(delta) <= 1.0F ? null : "голова не на точке: " + delta;
                });
    }

    /**
     * Отпускание взгляда: наклон возвращается к нулю, голова — к курсу тела, и
     * ведение после этого выключается само.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 200)
    public static void released_gaze_returns_head_forward(GameTestHelper helper) {
        platform(helper);
        BaseSurvivorNpcEntity npc = spawnNpc(helper, 2, 1, 2);
        npc.setYRot(0.0F);
        npc.setYBodyRot(0.0F);
        npc.setYHeadRot(0.0F);
        npc.setXRot(0.0F);

        BlockPos point = helper.absolutePos(new BlockPos(2, 1, 0));
        npc.aimGaze(point.getX() + 0.5D, point.getY() + 1.0D, point.getZ() + 0.5D);

        // Сначала взгляд занимается, иначе отпускание нечего проверять.
        helper.runAfterDelay(30, () -> {
            if (!npc.isGazeActive()) {
                helper.fail("взгляд не занялся за 30 тиков");
                return;
            }
            npc.releaseGaze();
            pollGaze(helper, 60, "взгляд отпущен", npc, new float[]{npc.getYHeadRot(), npc.getXRot()},
                    () -> {
                        if (npc.isGazeActive()) {
                            return "ведение взгляда не выключилось";
                        }
                        if (Math.abs(npc.getXRot()) > 1.0F) {
                            return "наклон не вернулся к нулю: " + npc.getXRot();
                        }
                        float delta = Mth.wrapDegrees(npc.yBodyRot - npc.getYHeadRot());
                        return Math.abs(delta) <= 1.0F ? null : "голова не вернулась к курсу тела: " + delta;
                    });
        });
    }

    /**
     * Шагает по тикам и падает, если шаг головы превысил {@link #STEP_LIMIT}
     * или условие не выполнилось за отведённые тики.
     *
     * <p>Предыдущие углы держатся в массиве {@code previous}: {@code [yaw, pitch]}.
     * Условие возвращает {@code null}, когда всё в порядке, иначе текст ошибки.
     */
    private static void pollGaze(GameTestHelper helper, int leftTicks, String what,
                                 BaseSurvivorEntity npc, float[] previous,
                                 StepCheck check) {
        float yaw = npc.getYHeadRot();
        float pitch = npc.getXRot();
        float yawStep = Mth.wrapDegrees(yaw - previous[0]);
        float pitchStep = pitch - previous[1];
        previous[0] = yaw;
        previous[1] = pitch;
        if (Math.abs(yawStep) > STEP_LIMIT || Math.abs(pitchStep) > STEP_LIMIT) {
            helper.fail("рывок головы на ходу: yaw " + yawStep + ", pitch " + pitchStep);
            return;
        }
        String problem;
        try {
            problem = check.run();
        } catch (RuntimeException e) {
            problem = String.valueOf(e.getMessage());
        }
        if (problem == null) {
            helper.succeed();
            return;
        }
        if (leftTicks <= 0) {
            helper.fail(what + ": не выполнено за отведённые тики, последнее: " + problem);
            return;
        }
        helper.runAfterDelay(1, () -> pollGaze(helper, leftTicks - 1, what, npc, previous, check));
    }

    private static void platform(GameTestHelper helper) {
        for (int x = 0; x <= 4; x++) {
            for (int z = 0; z <= 4; z++) {
                helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, 0, z)),
                        Blocks.STONE.defaultBlockState(), 3);
            }
        }
    }

    private static BaseSurvivorNpcEntity spawnNpc(GameTestHelper helper, int x, int y, int z) {
        BaseSurvivorNpcEntity npc = EntityType.byString("survivalpoints:base_survivor")
                .map(type -> (BaseSurvivorNpcEntity) type.create(helper.getLevel()))
                .orElseThrow(() -> new IllegalStateException("base_survivor не зарегистрирован"));
        BlockPos pos = helper.absolutePos(new BlockPos(x, y, z));
        // Прошлые сценарии файла оставляют своих NPC в тех же клетках — иначе
        // оставшийся NPC занимает место и мешает проверке.
        clearScene(helper);
        npc.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
        // Здесь проверяется только голова: пусть NPC стоит на месте, иначе он
        // уйдёт со сцены и помешает соседним сценариям общей области.
        npc.setNoAi(true);
        helper.getLevel().addFreshEntity(npc);
        return npc;
    }

    /** Убирает NPC и предметы прошлого сценария из площадки. */
    private static void clearScene(GameTestHelper helper) {
        BlockPos from = helper.absolutePos(new BlockPos(-1, -2, -1));
        BlockPos to = helper.absolutePos(new BlockPos(5, 4, 5)).offset(1, 1, 1);
        AABB area = new AABB(from, to);
        for (Entity leftover : helper.getLevel().getEntitiesOfClass(Entity.class, area,
                entity -> entity instanceof BaseSurvivorEntity || entity instanceof ItemEntity)) {
            leftover.discard();
        }
    }

    @FunctionalInterface
    private interface StepCheck {
        String run();
    }
}
