package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.ai.GuardianRangedAttackGoal;
import com.phian404.survivalpoints.init.GuardianTuning;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Оценка исхода аварийного отхода и блокировка после двух неудач подряд.
 *
 * <p>Сущности создаются без добавления в мир: проверяется только чистая
 * классификация по дистанции и счётчик на сущности, без AI и без влияния
 * на общую арену GameTest.
 */
@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class GuardianRetreatOutcomeGameTests {

    private GuardianRetreatOutcomeGameTests() {
    }

    /** Три исхода по дистанции до той же цели в начале и конце попытки. */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100, batch = "guardRetreatOutcome")
    public static void emergency_outcome_three_way(GameTestHelper helper) {
        require(GuardianRangedAttackGoal.classifyEmergencyOutcome(1.4D, 2.6D)
                        == BaseGuardianEntity.EmergencyOutcome.SUCCESS,
                "2.6 блока — успех");
        require(GuardianRangedAttackGoal.classifyEmergencyOutcome(1.4D, 2.4D)
                        == BaseGuardianEntity.EmergencyOutcome.PARTIAL,
                "рост с 1.4 до 2.4 — частичный успех");
        require(GuardianRangedAttackGoal.classifyEmergencyOutcome(1.4D, 1.5D)
                        == BaseGuardianEntity.EmergencyOutcome.FAILURE,
                "рост с 1.4 до 1.5 — неудача");
        helper.succeed();
    }

    /** Частичный успех не увеличивает и не сбрасывает счётчик; успех сбрасывает. */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100, batch = "guardRetreatOutcome")
    public static void partial_success_keeps_failure_count(GameTestHelper helper) {
        BaseGuardianEntity guard = newGuardian(helper);
        Mob target = newZombie(helper);
        guard.setTarget(target);

        guard.noteEmergencyOutcome(BaseGuardianEntity.EmergencyOutcome.FAILURE);
        require(guard.getEmergencyFailures() == 1, "первая неудача — счётчик 1");
        guard.noteEmergencyOutcome(BaseGuardianEntity.EmergencyOutcome.PARTIAL);
        require(guard.getEmergencyFailures() == 1, "частичный успех не меняет счётчик");
        require(!guard.isEmergencyLocked(), "после одной неудачи блокировки нет");

        guard.noteEmergencyOutcome(BaseGuardianEntity.EmergencyOutcome.SUCCESS);
        require(guard.getEmergencyFailures() == 0, "успех сбрасывает счётчик");
        helper.succeed();
    }

    /** Две неудачи подряд запирают отход; смена или потеря цели снимает запор. */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100, batch = "guardRetreatOutcome")
    public static void emergency_lock_after_two_failures(GameTestHelper helper) {
        BaseGuardianEntity guard = newGuardian(helper);
        Mob first = newZombie(helper);
        Mob second = newZombie(helper);
        guard.setTarget(first);

        guard.noteEmergencyOutcome(BaseGuardianEntity.EmergencyOutcome.PARTIAL);
        guard.noteEmergencyOutcome(BaseGuardianEntity.EmergencyOutcome.FAILURE);
        require(!guard.isEmergencyLocked(), "одна неудача не запирает отход");
        guard.noteEmergencyOutcome(BaseGuardianEntity.EmergencyOutcome.PARTIAL);
        guard.noteEmergencyOutcome(BaseGuardianEntity.EmergencyOutcome.FAILURE);
        require(guard.getEmergencyFailures() == GuardianTuning.EMERGENCY_FAILURES_BEFORE_LOCK,
                "две неудачи накоплены");
        require(guard.isEmergencyLocked(), "две неудачи подряд запирают отход");

        guard.setTarget(first);
        require(guard.isEmergencyLocked(), "та же цель блокировку не снимает");

        guard.setTarget(second);
        require(!guard.isEmergencyLocked(), "новая цель снимает блокировку");
        require(guard.getEmergencyFailures() == 0, "новая цель сбрасывает счётчик");

        guard.noteEmergencyOutcome(BaseGuardianEntity.EmergencyOutcome.FAILURE);
        guard.noteEmergencyOutcome(BaseGuardianEntity.EmergencyOutcome.FAILURE);
        require(guard.isEmergencyLocked(), "две неудачи по новой цели снова запирают");
        guard.setTarget(null);
        require(!guard.isEmergencyLocked(), "потеря цели снимает блокировку");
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

    private static Mob newZombie(GameTestHelper helper) {
        Mob zombie = (Mob) EntityType.ZOMBIE.create(helper.getLevel());
        if (zombie == null) {
            throw new IllegalStateException("зомби не создан");
        }
        zombie.setNoAi(true);
        return zombie;
    }
}
