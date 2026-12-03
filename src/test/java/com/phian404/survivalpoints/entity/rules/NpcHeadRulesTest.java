package com.phian404.survivalpoints.entity.rules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Ограничение шага головы NPC за тик. */
class NpcHeadRulesTest {

    private static final float EPS = 1.0E-4F;

    @Test
    void small_step_is_kept_as_is() {
        assertEquals(5.0F, NpcHeadRules.clampYawStep(0.0F, 5.0F, 10.0F), EPS);
        assertEquals(5.0F, NpcHeadRules.clampPitchStep(0.0F, 5.0F, 10.0F), EPS);
    }

    @Test
    void step_on_the_border_is_kept() {
        assertEquals(10.0F, NpcHeadRules.clampYawStep(0.0F, 10.0F, 10.0F), EPS);
        assertEquals(-10.0F, NpcHeadRules.clampPitchStep(0.0F, -10.0F, 10.0F), EPS);
    }

    @Test
    void big_turn_is_cut_to_the_limit_in_both_directions() {
        assertEquals(10.0F, NpcHeadRules.clampYawStep(0.0F, 50.0F, 10.0F), EPS);
        assertEquals(-10.0F, NpcHeadRules.clampYawStep(0.0F, -50.0F, 10.0F), EPS);
    }

    @Test
    void big_pitch_is_cut_to_the_limit() {
        assertEquals(-10.0F, NpcHeadRules.clampPitchStep(-20.0F, 20.0F, 10.0F), EPS,
                "прыжок на сорок градусов режется до десяти от исходного наклона");
        assertEquals(-30.0F, NpcHeadRules.clampPitchStep(-20.0F, -50.0F, 10.0F), EPS);
    }

    @Test
    void wrap_across_180_counts_as_a_small_step() {
        assertEquals(-179.0F, NpcHeadRules.clampYawStep(179.0F, -179.0F, 10.0F), EPS,
                "два градуса через 180 не режутся как рывок на 358");
    }

    @Test
    void wrap_beyond_the_limit_still_respects_the_short_arc() {
        assertEquals(169.0F, NpcHeadRules.clampYawStep(179.0F, 150.0F, 10.0F), EPS,
                "поворот идёт назад по короткой дуге");
    }
}
