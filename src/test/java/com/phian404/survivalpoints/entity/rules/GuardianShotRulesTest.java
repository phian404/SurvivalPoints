package com.phian404.survivalpoints.entity.rules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Баллистика арбалета: упреждение, гравитация и точка вылета. */
class GuardianShotRulesTest {

    private static final double EPS = 1.0E-9D;

    private static GuardianShotRules.Vector v(double x, double y, double z) {
        return new GuardianShotRules.Vector(x, y, z);
    }

    @Test
    void horizontal_direction_points_at_the_target_and_is_normalized() {
        GuardianShotRules.Vector dir = GuardianShotRules.horizontalTowards(0.0D, 0.0D,
                3.0D, 4.0D, 0.0D, 0.0D);
        assertEquals(0.6D, dir.x(), EPS);
        assertEquals(0.8D, dir.z(), EPS);
        assertEquals(0.0D, dir.y(), EPS);
    }

    @Test
    void horizontal_direction_falls_back_to_the_look_when_target_is_straight_up() {
        GuardianShotRules.Vector dir = GuardianShotRules.horizontalTowards(5.0D, 5.0D,
                5.0D, 5.0D, 0.0D, 2.0D);
        assertEquals(0.0D, dir.x(), EPS);
        assertEquals(1.0D, dir.z(), EPS, "нулевая горизонталь заменяется взглядом");
    }

    @Test
    void horizontal_direction_falls_back_to_fixed_axis_when_look_is_also_degenerate() {
        GuardianShotRules.Vector dir = GuardianShotRules.horizontalTowards(5.0D, 5.0D,
                5.0D, 5.0D, 0.0D, 0.0D);
        assertEquals(1.0D, dir.z(), EPS, "оба варианта нулевые — берём +Z");
    }

    @Test
    void stationary_target_is_aimed_at_its_eyes() {
        GuardianShotRules.Solution lead = GuardianShotRules.lead(v(0.0D, 0.0D, 0.0D), 1.6D,
                v(0.0D, 0.0D, 0.0D), v(0.0D, 1.5D, 0.0D), 3.0D, 1.0D);
        assertEquals(0.0D, lead.aim().x(), EPS);
        assertEquals(1.6D, lead.aim().y(), EPS, "стоячая цель — ровно в глаза");
        assertEquals(0.0D, lead.aim().z(), EPS);
    }

    @Test
    void moving_target_gets_lead_ahead_of_its_motion() {
        GuardianShotRules.Solution lead = GuardianShotRules.lead(v(0.0D, 0.0D, 0.0D), 0.0D,
                v(0.2D, 0.0D, 0.0D), v(0.0D, 0.0D, 10.0D), 3.0D, 1.0D);
        assertTrue(lead.aim().x() > 0.0D, "упреждение сдвигает точку по ходу цели");
        assertEquals(0.0D, lead.aim().z(), EPS);
    }

    @Test
    void flight_time_is_distance_over_speed() {
        GuardianShotRules.Solution lead = GuardianShotRules.lead(v(0.0D, 0.0D, 0.0D), 0.0D,
                v(0.0D, 0.0D, 0.0D), v(0.0D, 0.0D, 0.0D), 2.0D, 0.0D);
        assertEquals(0.0D, lead.flightTicks(), EPS);
    }

    @Test
    void aim_is_unit_length_and_lifted_for_gravity() {
        GuardianShotRules.Solution shot = GuardianShotRules.solve(
                v(0.0D, 1.62D, 0.0D), v(20.0D, 0.0D, 0.0D), 1.62D,
                v(0.0D, 0.0D, 0.0D), v(0.0D, 0.0D, 1.0D),
                3.0D, 0.0D, 0.05D, 0.0D, 0.0D, 0.0D);
        assertEquals(1.0D, shot.aim().length(), EPS, "направление всегда единичное");
        assertTrue(shot.aim().y() > 0.0D, "сброс от гравитации поднимает прицел");
    }

    @Test
    void spawn_is_pushed_forward_and_down_from_the_eye() {
        GuardianShotRules.Solution shot = GuardianShotRules.solve(
                v(0.0D, 1.62D, 0.0D), v(20.0D, 0.0D, 0.0D), 1.62D,
                v(0.0D, 0.0D, 0.0D), v(0.0D, 0.0D, 1.0D),
                3.0D, 0.0D, 0.05D, 0.5D, 0.3D, 0.1D);
        assertTrue(shot.spawn().x() > 0.5D, "точка вылета уходит вперёд");
        assertEquals(1.62D - 0.1D, shot.spawn().y(), EPS, "и опускается на заданную величину");
    }

    @Test
    void vector_helpers_match_the_expected_math() {
        assertEquals(25.0D, v(3.0D, 4.0D, 0.0D).lengthSqr(), EPS);
        assertEquals(5.0D, v(3.0D, 4.0D, 0.0D).length(), EPS);
        assertEquals(1.0D, v(0.0D, 7.0D, 0.0D).normalize().length(), EPS);
        assertEquals(0.0D, v(0.0D, 0.0D, 0.0D).normalize().length(), EPS,
                "почти нулевой вектор нормализуется в ноль, как Vec3");
        assertEquals(0.0D, v(1.0D, 2.0D, 3.0D).flat().y(), EPS);
    }
}
