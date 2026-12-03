package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.config.GuardianTuning;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * GameTest-сценарии поворота стража на посту и в бою.
 *
 * <p>Поворот считается во внутренних полях {@code bodyYaw}/{@code headYaw} и
 * только потом попадает в {@code yRot}/{@code yHeadRot} (и то лишь когда корпус
 * уже на цели). Поэтому проверяется именно внутреннее состояние: шаг корпуса за
 * тик ограничен {@code FACE_TURN_SPEED_DEG}, а голова не отрывается от корпуса
 * больше чем на {@code MAX_HEAD_YAW_OFFSET}. Оба числа берутся из
 * {@link GuardianTuning}, чтобы тест не разошёлся с настройкой.
 */
@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class GuardianFacingGameTests {

    /** Запас на округление float при сравнении шага и предела. */
    private static final float EPS = 0.01F;

    /**
     * Довод корпуса: каждый тик не больше {@code FACE_TURN_SPEED_DEG}, без
     * перелёта, и за отведённые шаги курс доходит до цели.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100)
    public static void body_turn_is_smooth_and_converges(GameTestHelper helper) {
        BaseGuardianEntity guard = spawnGuardian(helper);
        if (guard == null) {
            return;
        }
        float target = 90.0F;
        float limit = GuardianTuning.FACE_TURN_SPEED_DEG + EPS;
        float previous = guard.getFacingBodyYaw();
        for (int i = 0; i < 40; i++) {
            guard.turnTowardsYaw(target);
            float current = guard.getFacingBodyYaw();
            float step = Mth.wrapDegrees(current - previous);
            if (Math.abs(step) > limit) {
                helper.fail("шаг корпуса больше предела: " + step + " при лимите " + limit);
                return;
            }
            previous = current;
        }
        float residue = Mth.wrapDegrees(target - guard.getFacingBodyYaw());
        if (Math.abs(residue) > GuardianTuning.FACE_SNAP_ANGLE + EPS) {
            helper.fail("корпус не дошёл до цели за 40 шагов, осталось " + residue);
            return;
        }
        helper.succeed();
    }

    /**
     * Голова может обгонять корпус, но не дальше {@code MAX_HEAD_YAW_OFFSET},
     * и её шаг тоже ограничен.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100)
    public static void head_offset_stays_within_limit(GameTestHelper helper) {
        BaseGuardianEntity guard = spawnGuardian(helper);
        if (guard == null) {
            return;
        }
        float target = 180.0F;
        float offsetLimit = GuardianTuning.MAX_HEAD_YAW_OFFSET + EPS;
        float headStepLimit = GuardianTuning.FACE_HEAD_SPEED_DEG + EPS;
        float previousHead = guard.getSyncedHeadYaw();
        for (int i = 0; i < 40; i++) {
            guard.turnTowardsYaw(target);
            float head = guard.getSyncedHeadYaw();
            float offset = Mth.wrapDegrees(head - guard.getFacingBodyYaw());
            if (Math.abs(offset) > offsetLimit) {
                helper.fail("голова оторвалась от корпуса: " + offset + " при пределе " + offsetLimit);
                return;
            }
            float step = Mth.wrapDegrees(head - previousHead);
            if (Math.abs(step) > headStepLimit) {
                helper.fail("шаг головы больше предела: " + step + " при лимите " + headStepLimit);
                return;
            }
            previousHead = head;
        }
        helper.succeed();
    }

    private static BaseGuardianEntity spawnGuardian(GameTestHelper helper) {
        BaseGuardianEntity guard = EntityType.byString("survivalpoints:base_guardian")
                .map(type -> (BaseGuardianEntity) type.create(helper.getLevel()))
                .orElseThrow(() -> new IllegalStateException("base_guardian не зарегистрирован"));
        for (int x = 0; x <= 4; x++) {
            for (int z = 0; z <= 4; z++) {
                helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, 0, z)),
                        Blocks.STONE.defaultBlockState(), 3);
            }
        }
        BlockPos pos = helper.absolutePos(new BlockPos(2, 1, 2));
        guard.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
        // Поворот считается вручную, ИИ только мешал бы: он дёргает курс
        // движениями и целями.
        guard.setNoAi(true);
        helper.getLevel().addFreshEntity(guard);
        return guard;
    }
}
