package com.phian404.survivalpoints.entity.rules;

import com.phian404.survivalpoints.config.GuardianTuning;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Повороты стража: шаг сглаживания, предел головы и наклон. */
class GuardianFacingRulesTest {

    private static final float EPS = 1.0E-4F;

    @Test
    void snap_angle_finishes_the_turn() {
        GuardianFacingRules.YawStep step = GuardianFacingRules.advance(10.0F, 10.5F, 30.0F);
        assertTrue(step.snapped(), "остаток меньше угла схлопывания — доворот закончен");
        assertEquals(10.5F, step.yaw(), EPS);
    }

    @Test
    void snap_angle_border_is_counted_as_finished() {
        float desired = GuardianTuning.FACE_SNAP_ANGLE;
        GuardianFacingRules.YawStep step = GuardianFacingRules.advance(0.0F, desired, 30.0F);
        assertTrue(step.snapped(), "граница включена в схлопывание");
        assertEquals(desired, step.yaw(), EPS);
    }

    @Test
    void step_beyond_the_limit_is_clamped_for_the_body() {
        GuardianFacingRules.YawStep step = GuardianFacingRules.advance(0.0F, 90.0F, 24.0F);
        assertFalse(step.snapped());
        float smoothingStep = 90.0F * GuardianTuning.FACE_SMOOTHING;
        assertEquals(Math.min(smoothingStep, GuardianTuning.FACE_TURN_SPEED_DEG), step.yaw(), EPS,
                "шаг ограничен скоростью корпуса");
    }

    @Test
    void head_turns_faster_than_the_body() {
        float body = GuardianFacingRules.advance(0.0F, 90.0F, GuardianTuning.FACE_TURN_SPEED_DEG).yaw();
        float head = GuardianFacingRules.advance(0.0F, 90.0F, GuardianTuning.FACE_HEAD_SPEED_DEG).yaw();
        assertTrue(head > body, "голова догоняет цель быстрее корпуса");
    }

    @Test
    void turn_across_the_wrap_boundary_takes_the_short_way() {
        GuardianFacingRules.YawStep step = GuardianFacingRules.advance(170.0F, -170.0F, 24.0F);
        assertFalse(step.snapped());
        assertTrue(Math.abs(step.yaw()) > 170.0F, "поворот идёт через 180, а не вокруг нуля");
    }

    @Test
    void head_offset_is_limited_and_keeps_the_sign() {
        assertEquals(30.0F, GuardianFacingRules.headOffset(30.0F, 0.0F, 75.0F), EPS);
        assertEquals(-30.0F, GuardianFacingRules.headOffset(-30.0F, 0.0F, 75.0F), EPS);
        assertEquals(75.0F, GuardianFacingRules.headOffset(120.0F, 0.0F, 75.0F), EPS,
                "за пределом отклонение упирается в предел");
        assertEquals(-75.0F, GuardianFacingRules.headOffset(-120.0F, 0.0F, 75.0F), EPS);
    }

    @Test
    void head_offset_measures_the_short_way_around() {
        assertEquals(-20.0F, GuardianFacingRules.headOffset(350.0F, 10.0F, 75.0F), EPS,
                "350 и 10 — это минус двадцать градусов, а не плюс триста сорок");
    }

    @Test
    void limited_head_yaw_never_leaves_the_body_cone() {
        float head = GuardianFacingRules.limitedHeadYaw(170.0F, 0.0F, 75.0F);
        assertEquals(75.0F, head, EPS);
        float inside = GuardianFacingRules.limitedHeadYaw(40.0F, 0.0F, 75.0F);
        assertEquals(40.0F, inside, EPS, "внутри конуса курс не меняется");
    }

    @Test
    void pitch_is_negative_when_the_target_is_above() {
        float up = GuardianFacingRules.pitchTowards(2.0D, 4.0D, GuardianTuning.MAX_HEAD_PITCH);
        assertTrue(up < 0.0F, "цель выше — наклон вверх");
        assertEquals((float) -Math.toDegrees(Math.atan2(2.0D, 4.0D)), up, EPS);

        float down = GuardianFacingRules.pitchTowards(-2.0D, 4.0D, GuardianTuning.MAX_HEAD_PITCH);
        assertTrue(down > 0.0F, "цель ниже — наклон вниз");
    }

    @Test
    void pitch_is_zero_when_target_is_at_the_same_point() {
        assertEquals(0.0F, GuardianFacingRules.pitchTowards(0.0D, 0.0D, 35.0F), EPS);
    }

    @Test
    void pitch_is_limited_vertically() {
        float steep = GuardianFacingRules.pitchTowards(10.0D, 0.1D, GuardianTuning.MAX_HEAD_PITCH);
        assertEquals(-GuardianTuning.MAX_HEAD_PITCH, steep, EPS);
    }

    @Test
    void head_leads_only_while_standing_facing_the_target() {
        assertTrue(GuardianFacingRules.headFirstTurn(true, false, false, 0.0D),
                "стоит на месте лицом к цели — голову ведём первой");
        assertTrue(GuardianFacingRules.headFirstTurn(true, false, false,
                        GuardianTuning.FACE_HEAD_FIRST_MAX_SPEED_SQR),
                "на самом пороге скорости страж ещё считается стоящим");
        assertFalse(GuardianFacingRules.headFirstTurn(true, false, false,
                        GuardianTuning.FACE_HEAD_FIRST_MAX_SPEED_SQR * 2.0D),
                "уже едет — корпус и голова поворачиваются одновременно");
        assertFalse(GuardianFacingRules.headFirstTurn(true, true, false, 0.0D),
                "активный шаг control-а при нулевой скорости — это strafe");
        assertFalse(GuardianFacingRules.headFirstTurn(true, false, true, 0.0D),
                "отступление поворачивает корпус вместе с головой");
        assertFalse(GuardianFacingRules.headFirstTurn(false, false, false, 0.0D),
                "пока корпус не смотрит на цель, догонять нечего");
    }

    @Test
    void body_starts_turning_when_the_head_reached_the_threshold() {
        float threshold = GuardianTuning.BODY_TURN_START_DEG;
        assertTrue(GuardianFacingRules.headReachedTurnStart(
                        threshold - GuardianTuning.FACE_SNAP_ANGLE, 80.0F),
                "голова дошла до порога — корпус стартует");
        assertFalse(GuardianFacingRules.headReachedTurnStart(20.0F, 80.0F),
                "голова ещё близко к корпусу — рано");
        assertFalse(GuardianFacingRules.headReachedTurnStart(-50.0F, 80.0F),
                "знаки разные — корпус развернулся бы вслепую");
        assertFalse(GuardianFacingRules.headReachedTurnStart(50.0F, 20.0F),
                "цель ближе порога — корпус не нужен");
    }

    @Test
    void symmetric_deviation_mirrors_the_decision() {
        float threshold = GuardianTuning.BODY_TURN_START_DEG;
        assertEquals(
                GuardianFacingRules.headReachedTurnStart(threshold, 80.0F),
                GuardianFacingRules.headReachedTurnStart(-threshold, -80.0F),
                "стороны равноправны");
    }
}
