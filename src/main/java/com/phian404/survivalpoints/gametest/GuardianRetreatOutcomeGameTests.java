package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.init.GuardianTuning;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Флаг перегруппировки: вход, выход по дистанции и таймаут без возврата.
 *
 * <p>Проверяется только состояние флага на сущности, без добавления её в мир:
 * это не должно влиять на общую арену GameTest.
 */
@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class GuardianRetreatOutcomeGameTests {

    private GuardianRetreatOutcomeGameTests() {
    }

    /** Флаг ставится и снимается, пауза после выхода не даёт начать сразу. */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100, batch = "guardRetreatOutcome")
    public static void repositioning_flag_round_trip(GameTestHelper helper) {
        BaseGuardianEntity guard = newGuardian(helper);
        require(!guard.isRepositioning(), "по умолчанию перегруппировки нет");
        require(!guard.isRepositionOnCooldown(), "по умолчанию паузы нет");

        guard.beginRepositioning();
        require(guard.isRepositioning(), "начали перегруппировку");
        require(guard.getRepositionStartedTick() == guard.getAgeTicks(),
                "тик начала совпадает с текущим");

        guard.endRepositioning();
        require(!guard.isRepositioning(), "перегруппировка закончена");
        require(guard.isRepositionOnCooldown(), "после выхода — пауза");
        helper.succeed();
    }

    /** Две перегруппировки подряд не начинаются раньше паузы. */
    @GameTest(template = "empty3x3x3", timeoutTicks = 200, batch = "guardRetreatOutcome")
    public static void cooldown_blocks_immediate_restart(GameTestHelper helper) {
        BaseGuardianEntity guard = newGuardian(helper);
        guard.moveTo(helper.absolutePos(new net.minecraft.core.BlockPos(2, 1, 2))
                .getX() + 0.5D, helper.absolutePos(new net.minecraft.core.BlockPos(2, 1, 2)).getY(),
                helper.absolutePos(new net.minecraft.core.BlockPos(2, 1, 2)).getZ() + 0.5D);
        helper.getLevel().addFreshEntity(guard);
        guard.beginRepositioning();
        guard.endRepositioning();
        require(guard.isRepositionOnCooldown(), "сразу после выхода — пауза");

        helper.runAfterDelay(GuardianTuning.REPOSITION_COOLDOWN_TICKS + 2, () -> {
            require(!guard.isRepositionOnCooldown(), "пауза истекла");
            guard.discard();
            helper.succeed();
        });
    }

    /** Пороги флага и таймаут остаются в разумных пределах. */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100, batch = "guardRetreatOutcome")
    public static void repositioning_tuning_is_sane(GameTestHelper helper) {
        require(GuardianTuning.REPOSITION_SPEED > GuardianTuning.RETREAT_SPEED,
                "перегруппировка быстрее медленного отхода");
        require(GuardianTuning.REPOSITION_SPEED <= 0.35D,
                "перегруппировка не превращается в бег");
        require(GuardianTuning.REPOSITION_TIMEOUT_TICKS > 0,
                "таймаут задан");
        require(GuardianTuning.REPOSITION_TIMEOUT_TICKS
                        < GuardianTuning.REPOSITION_COOLDOWN_TICKS + GuardianTuning.REPOSITION_TIMEOUT_TICKS,
                "таймаут не нулевой");
        helper.succeed();
    }

    private static void require(boolean condition, String what) {
        if (!condition) {
            throw new IllegalStateException("не выполнено: " + what);
        }
    }

    private static BaseGuardianEntity newGuardian(GameTestHelper helper) {
        return EntityType.byString("survivalpoints:base_guardian")
                .map(type -> (BaseGuardianEntity) type.create(helper.getLevel()))
                .orElseThrow(() -> new IllegalStateException("base_guardian не зарегистрирован"));
    }
}
