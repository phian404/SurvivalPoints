package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.ai.NpcLookHelper;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * GameTest-сценарии общей ориентации NPC.
 *
 * <p>{@link NpcLookHelper} вынесен из гол-ов, чтобы «посмотреть на блок» работало
 * одинаково у стража и у обычного NPC. Важная часть — что для выжившего
 * используется собственное ведение взгляда ({@code aimGaze}), а не ванильный
 * {@code LookControl}: иначе голова дёргается между тиками AI-цели.
 */
@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class NpcLookHelperGameTests {

    /** Допустимое отклонение курса головы, градусы. */
    private static final float TOLERANCE = 10.0F;

    /**
     * Страж поворачивает голову на блок и отпускает взгляд обратно.
     *
     * <p>Регресс на вынос хелпера: раньше ветка «свой взгляд» работала только для
     * NPC, и страж шёл через {@code LookControl}.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 200)
    public static void look_helper_turns_survivor_head_and_releases(GameTestHelper helper) {
        platform(helper);
        BaseGuardianEntity guard = spawnGuardian(helper);
        BlockPos east = helper.absolutePos(new BlockPos(4, 1, 2));

        NpcLookHelper.lookAtBlock(guard, east);
        if (!guard.isGazeActive()) {
            helper.fail("голову ведёт LookControl, а не сама сущность");
            return;
        }

        pollUntil(helper, 60, "страж смотрит на блок", () -> {
            NpcLookHelper.releaseGaze(guard);
            pollUntil(helper, 80, "взгляд отпущен", () -> discardAndSucceed(helper, guard), () -> {
                if (guard.isGazeActive()) {
                    throw new IllegalStateException("взгляд не отпустился, yaw="
                            + guard.getYHeadRot());
                }
                if (NpcLookHelper.isFacingBlock(guard, east, TOLERANCE)) {
                    throw new IllegalStateException("голова осталась на блоке, yaw="
                            + guard.getYHeadRot());
                }
            });
        }, () -> {
            if (!NpcLookHelper.isFacingBlock(guard, east, TOLERANCE)) {
                throw new IllegalStateException("голова не на блоке: yaw="
                        + guard.getYHeadRot() + " pitch=" + guard.getXRot());
            }
        });
    }

    /** Моб без своего ведения взгляда идёт через {@code LookControl} и тоже поворачивается. */
    @GameTest(template = "empty3x3x3", timeoutTicks = 200)
    public static void look_helper_turns_plain_mob_head(GameTestHelper helper) {
        platform(helper);
        Mob zombie = EntityType.ZOMBIE.create(helper.getLevel());
        if (zombie == null) {
            helper.fail("зомби не создан");
            return;
        }
        BlockPos pos = helper.absolutePos(new BlockPos(2, 1, 2));
        zombie.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
        zombie.setYBodyRot(0.0F);
        zombie.setYHeadRot(0.0F);
        // noAi нельзя: ванильный серверный тик, а с ним и LookControl, при нём
        // не запускается вовсе. Гол выполняет вызов каждый тик, поэтому и здесь
        // запрашиваем взгляд перед каждой проверкой.
        helper.getLevel().addFreshEntity(zombie);

        BlockPos east = helper.absolutePos(new BlockPos(4, 1, 2));
        NpcLookHelper.lookAtBlock(zombie, east);
        pollUntil(helper, 60, "обычный моб смотрит на блок", () -> {
            zombie.discard();
            helper.succeed();
        }, () -> {
            NpcLookHelper.lookAtBlock(zombie, east);
            if (!NpcLookHelper.isFacingBlock(zombie, east, TOLERANCE)) {
                throw new IllegalStateException("голова не на блоке: yaw="
                        + zombie.getYHeadRot());
            }
        });
    }

    /**
     * Клетка под ногами считается видимой без поворота: азимут на неё не
     * определён, и проверка не должна требовать разворота.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 200)
    public static void look_helper_treats_underfoot_block_as_faced(GameTestHelper helper) {
        platform(helper);
        BaseGuardianEntity guard = spawnGuardian(helper);
        BlockPos feet = guard.blockPosition();
        BlockPos behind = helper.absolutePos(new BlockPos(2, 1, 0));

        if (!NpcLookHelper.isFacingBlock(guard, feet, 0.0F)) {
            helper.fail("клетка под ногами не считается видимой");
            return;
        }

        NpcLookHelper.lookAtBlock(guard, helper.absolutePos(new BlockPos(4, 1, 2)));
        pollUntil(helper, 60, "страж смотрит на восточный блок", () -> {
            if (NpcLookHelper.isFacingBlock(guard, behind, TOLERANCE)) {
                throw new IllegalStateException(
                        "клетка сзади видна, хотя голова повёрнута на восток: yaw="
                                + guard.getYHeadRot());
            }
            discardAndSucceed(helper, guard);
        }, () -> {
            if (!guard.isGazeActive()) {
                throw new IllegalStateException("взгляд стража сброшен");
            }
        });
    }

    /**
     * Повторяет проверку раз в тик, пока она не пройдёт, и падает с последней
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

    private static void platform(GameTestHelper helper) {
        for (int x = 0; x <= 4; x++) {
            for (int z = 0; z <= 4; z++) {
                helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, 0, z)),
                        Blocks.STONE.defaultBlockState(), 3);
            }
        }
    }

    private static BaseGuardianEntity spawnGuardian(GameTestHelper helper) {
        for (BaseGuardianEntity leftover : helper.getLevel().getEntitiesOfClass(
                BaseGuardianEntity.class, area(helper))) {
            leftover.discard();
        }
        BaseGuardianEntity guard = EntityType.byString("survivalpoints:base_guardian")
                .map(type -> (BaseGuardianEntity) type.create(helper.getLevel()))
                .orElseThrow(() -> new IllegalStateException("base_guardian не зарегистрирован"));
        BlockPos pos = helper.absolutePos(new BlockPos(2, 1, 2));
        guard.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
        guard.setYBodyRot(0.0F);
        guard.setYHeadRot(0.0F);
        // Проверяется только ориентация: страж не должен уйти с клетки.
        guard.setNoAi(true);
        helper.getLevel().addFreshEntity(guard);
        return guard;
    }

    private static AABB area(GameTestHelper helper) {
        BlockPos from = helper.absolutePos(new BlockPos(-1, -2, -1));
        BlockPos to = helper.absolutePos(new BlockPos(5, 4, 5)).offset(1, 1, 1);
        return new AABB(from, to);
    }

    private static void discardAndSucceed(GameTestHelper helper, BaseGuardianEntity guard) {
        guard.discard();
        helper.succeed();
    }
}
