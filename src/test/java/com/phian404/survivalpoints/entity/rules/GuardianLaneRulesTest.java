package com.phian404.survivalpoints.entity.rules;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Линия огня: перекрывает ли союзник отрезок до цели. */
class GuardianLaneRulesTest {

    private static final double EPS = 1.0E-6D;

    private static GuardianLaneRules.Box body(double cx, double cy, double cz) {
        return new GuardianLaneRules.Box(cx - 0.3D, cy, cz - 0.3D, cx + 0.3D, cy + 1.8D, cz + 0.3D);
    }

    private static GuardianLaneRules.Point eye(double x, double z) {
        return new GuardianLaneRules.Point(x, 1.6D, z);
    }

    @Test
    void ally_on_the_line_blocks_the_shot() {
        GuardianLaneRules.Point guard = eye(0.0D, 0.0D);
        GuardianLaneRules.Point target = eye(10.0D, 0.0D);
        assertTrue(GuardianLaneRules.intersects(guard, target, body(5.0D, 0.0D, 0.0D)),
                "союзник ровно между стражем и целью перекрывает линию");
    }

    @Test
    void ally_behind_the_target_does_not_block() {
        GuardianLaneRules.Point guard = eye(0.0D, 0.0D);
        GuardianLaneRules.Point target = eye(10.0D, 0.0D);
        assertFalse(GuardianLaneRules.intersects(guard, target, body(15.0D, 0.0D, 0.0D)),
                "за целью стрелять не мешает");
    }

    @Test
    void ally_beside_or_above_does_not_block() {
        GuardianLaneRules.Point guard = eye(0.0D, 0.0D);
        GuardianLaneRules.Point target = eye(10.0D, 0.0D);
        assertFalse(GuardianLaneRules.intersects(guard, target, body(5.0D, 0.0D, 5.0D)),
                "в стороне от линии не мешает");
        assertFalse(GuardianLaneRules.intersects(guard, target, body(5.0D, 6.0D, 0.0D)),
                "выше линии не мешает");
    }

    @Test
    void blocked_checks_every_ally() {
        GuardianLaneRules.Point guard = eye(0.0D, 0.0D);
        GuardianLaneRules.Point target = eye(10.0D, 0.0D);
        List<GuardianLaneRules.Box> allies = List.of(
                body(5.0D, 0.0D, 5.0D),
                body(5.0D, 0.0D, 0.0D));
        assertTrue(GuardianLaneRules.blocked(guard, target, allies),
                "достаточно одного союзника на линии");
        assertFalse(GuardianLaneRules.blocked(guard, target,
                        List.of(body(5.0D, 0.0D, 5.0D))),
                "без перекрытий линия свободна");
    }

    @Test
    void shot_ray_is_checked_past_the_target() {
        GuardianLaneRules.Point guard = eye(0.0D, 0.0D);
        GuardianLaneRules.Point target = eye(10.0D, 0.0D);
        // Союзник сразу за целью: пуля идёт дальше точки прицела.
        assertFalse(GuardianLaneRules.intersects(guard, target, body(11.5D, 0.0D, 0.0D)),
                "старая проверка обрывалась на цели");
        assertTrue(GuardianLaneRules.intersectsAlong(guard, target,
                        body(11.5D, 0.0D, 0.0D), 3.0D, 0.0D),
                "продолжение луча видит союзника за целью");
    }

    @Test
    void shot_ray_stops_at_the_extension_limit() {
        GuardianLaneRules.Point guard = eye(0.0D, 0.0D);
        GuardianLaneRules.Point target = eye(10.0D, 0.0D);
        // Дальше 3 блоков за целью луч не продолжается.
        assertFalse(GuardianLaneRules.intersectsAlong(guard, target,
                        body(14.0D, 0.0D, 0.0D), 3.0D, 0.0D),
                "за пределом продолжения союзник не мешает");
    }

    @Test
    void shot_ray_has_a_margin_for_bullet_width() {
        GuardianLaneRules.Point guard = eye(0.0D, 0.0D);
        GuardianLaneRules.Point target = eye(10.0D, 0.0D);
        // Край габарита в 0.2 от луча: луч нулевой толщины проходит рядом,
        // а с запасом 0.35 — уже попадание в своего.
        GuardianLaneRules.Box near = body(5.0D, 0.0D, 0.5D);
        assertFalse(GuardianLaneRules.intersectsAlong(guard, target, near, 0.0D, 0.0D),
                "без запаса луч проходит рядом");
        assertTrue(GuardianLaneRules.intersectsAlong(guard, target, near, 0.0D, 0.35D),
                "с запасом по толщине пули — перекрыто");

        GuardianLaneRules.Box far = body(5.0D, 0.0D, 1.0D);
        assertFalse(GuardianLaneRules.intersectsAlong(guard, target, far, 0.0D, 0.35D),
                "дальше запаса — свободно");
    }

    @Test
    void side_choice_uses_the_same_margin_as_the_shot() {
        GuardianLaneRules.Point target = eye(10.0D, 0.0D);
        // Габарит перекрывает левую боковую точку только с запасом: край
        // габарита в 0.2 от левого луча.
        List<GuardianLaneRules.Box> allies = List.of(body(5.0D, 0.0D, -1.0D));
        assertEquals(GuardianLaneRules.Side.RIGHT,
                GuardianLaneRules.chooseSide(target, eye(0.0D, -1.0D), eye(0.0D, 1.0D),
                        allies, 0.0D, 0.35D),
                "сторона, из которой выстрел всё равно перекрыт, не выбирается");
    }

    @Test
    void chooses_the_only_clear_side() {
        GuardianLaneRules.Point target = eye(10.0D, 0.0D);
        // Линия от левого глаза идёт через z = -0.5 на середине пути,
        // от правого — через z = +0.5. Габарит перекрывает только левую.
        List<GuardianLaneRules.Box> allies = List.of(body(5.0D, 0.0D, -0.5D));

        GuardianLaneRules.Side side = GuardianLaneRules.chooseSide(target,
                eye(0.0D, -1.0D), eye(0.0D, 1.0D), allies);
        assertEquals(GuardianLaneRules.Side.RIGHT, side,
                "слева союзник, справа свободно — шагаем вправо");
    }

    @Test
    void steps_aside_when_both_sides_are_clear() {
        GuardianLaneRules.Point target = eye(10.0D, 0.0D);
        // Союзник ровно перед стволом: обе боковые точки линию уже
        // освобождают, но шаг всё равно обязателен — иначе страж стоит и
        // молчит, хотя выстрел перекрыт.
        List<GuardianLaneRules.Box> allies = List.of(body(5.0D, 0.0D, 0.0D));

        GuardianLaneRules.Side side = GuardianLaneRules.chooseSide(target,
                eye(0.0D, -1.5D), eye(0.0D, 1.5D), allies);
        assertEquals(GuardianLaneRules.Side.LEFT, side,
                "сцена симметрична — при равном удалении шагаем влево");
    }

    @Test
    void steps_away_from_the_ally_when_both_sides_are_clear() {
        GuardianLaneRules.Point target = eye(10.0D, 0.0D);
        // Габарит стоит чуть левее ствола: линию перекрывает (z = 0 внутри
        // [-0.45, 0.15]), а правая боковая точка от него дальше левой.
        List<GuardianLaneRules.Box> allies = List.of(body(5.0D, 0.0D, -0.15D));

        GuardianLaneRules.Side side = GuardianLaneRules.chooseSide(target,
                eye(0.0D, -1.5D), eye(0.0D, 1.5D), allies);
        assertEquals(GuardianLaneRules.Side.RIGHT, side,
                "обе стороны свободны — шагаем туда, где союзник дальше");
    }

    @Test
    void does_not_step_when_neither_side_is_clear() {
        GuardianLaneRules.Point target = eye(10.0D, 0.0D);
        // Боковые точки на z = ∓1; габариты на z = ∓0.5 перекрывают каждую из
        // них (линия входит в z-диапазон [-0.8, -0.2] / [0.2, 0.8] на x = 5).
        assertEquals(GuardianLaneRules.Side.NONE,
                GuardianLaneRules.chooseSide(target, eye(0.0D, -1.0D), eye(0.0D, 1.0D),
                        List.of(body(5.0D, 0.0D, -0.5D), body(5.0D, 0.0D, 0.5D))),
                "обе перекрыты — короткий шаг не поможет");
    }

    @Test
    void sideways_points_right_of_the_line() {
        GuardianLaneRules.Point point = GuardianLaneRules.sideways(0.0D, 0.0D, 10.0D, 0.0D, 2.0D);
        assertEquals(0.0D, point.x(), EPS);
        assertEquals(2.0D, point.z(), EPS, "глядя на восток, вправо — это +Z");
    }
}
