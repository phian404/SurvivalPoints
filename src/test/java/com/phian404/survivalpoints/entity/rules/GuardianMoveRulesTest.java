package com.phian404.survivalpoints.entity.rules;

import com.phian404.survivalpoints.config.GuardianTuning;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Движение стража: курс шага, разворот, разгон и поправки скорости. */
class GuardianMoveRulesTest {

    private static final float EPS = 1.0E-4F;
    private static final double EPS_D = 1.0E-9D;

    @Test
    void forward_direction_gives_zero_yaw_and_plus_z() {
        assertEquals(0.0F, GuardianMoveRules.yawForDirection(0.0D, 1.0D), EPS);
        assertEquals(1.0D, GuardianMoveRules.directionZ(0.0F), EPS_D);
        assertEquals(0.0D, GuardianMoveRules.directionX(0.0F), EPS_D);
    }

    @Test
    void yaw_and_direction_are_mutually_inverse() {
        float yaw = GuardianMoveRules.yawForDirection(1.0D, 0.0D);
        assertEquals(-90.0F, yaw, EPS, "направление на +X — это yaw -90");
        assertEquals(1.0D, GuardianMoveRules.directionX(yaw), EPS_D);
        assertEquals(0.0D, GuardianMoveRules.directionZ(yaw), EPS_D);
    }

    @Test
    void turn_is_clamped_per_tick() {
        assertEquals(GuardianTuning.MOVE_TURN_SPEED_DEG,
                GuardianMoveRules.turnClamped(0.0F, 90.0F), EPS,
                "за тик курс не уходит дальше предела");
        assertEquals(-GuardianTuning.MOVE_TURN_SPEED_DEG,
                GuardianMoveRules.turnClamped(0.0F, -90.0F), EPS);
    }

    @Test
    void small_turn_is_taken_fully() {
        assertEquals(3.0F, GuardianMoveRules.turnClamped(0.0F, 3.0F), EPS);
    }

    @Test
    void turn_across_the_wrap_boundary_keeps_the_short_way() {
        assertEquals(-179.0F, GuardianMoveRules.turnClamped(179.0F, -179.0F), EPS,
                "два градуса через 180, а не 358 вокруг нуля");
    }

    @Test
    void standing_guard_reaches_target_speed_on_the_first_tick() {
        assertEquals(0.5D, GuardianMoveRules.approachSpeed(0.0D, 0.5D), EPS_D,
                "со стоячего места разгона нет");
    }

    @Test
    void moving_guard_accelerates_within_the_limit() {
        double next = GuardianMoveRules.approachSpeed(0.1D, 0.5D);
        assertEquals(0.1D + GuardianTuning.MOVE_ACCELERATION, next, EPS_D);
    }

    @Test
    void braking_also_respects_the_limit_and_never_goes_negative() {
        assertEquals(0.4D - GuardianTuning.MOVE_ACCELERATION,
                GuardianMoveRules.approachSpeed(0.4D, 0.0D), EPS_D);
        assertEquals(0.0D, GuardianMoveRules.approachSpeed(0.01D, 0.0D), EPS_D,
                "скорость не становится отрицательной");
    }

    @Test
    void aim_and_retreat_use_their_own_factors() {
        assertEquals(1.0D, GuardianMoveRules.combatSpeed(1.0D, false, false), EPS_D);
        assertEquals(GuardianTuning.AIM_MOVE_FACTOR,
                GuardianMoveRules.combatSpeed(1.0D, true, false), EPS_D);
        assertEquals(GuardianTuning.RETREAT_MOVE_FACTOR,
                GuardianMoveRules.combatSpeed(1.0D, true, true), EPS_D,
                "отход идёт по своему коэффициенту");
    }

    @Test
    void navigation_modifier_divides_by_attribute_speed() {
        assertEquals(2.0D, GuardianMoveRules.navModifier(0.5D, 0.25D), EPS_D);
        assertEquals(50.0D, GuardianMoveRules.navModifier(0.5D, 0.0D), EPS_D,
                "нулевая база заменяется минимумом 0.01");
    }
}
