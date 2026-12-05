package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Граница двора: квадрат, а не круг.
 *
 * <p>Двор со стороной {@code 2*radius+1} — квадрат, поэтому грядка в углу
 * внутри забора обязана попадать в рабочую зону фермера. Регресс: круглое
 * правило радиуса {@code radius} отсекало угол и фермер не шёл к крайней
 * пшенице у края лагеря.
 */
class CampBorderTest {

    @Test
    void centre_and_edge_cells_are_inside() {
        assertTrue(CampBorder.inside(0, 0, 10, 0), "центр");
        assertTrue(CampBorder.inside(10, 0, 10, 0), "забор по середине стороны");
        assertTrue(CampBorder.inside(0, -10, 10, 0), "забор по середине стороны");
    }

    @Test
    void corner_cell_inside_the_fence_is_inside() {
        // Грядка в угловом модуле: 8 клеток от центра по обеим осям, до забора 2.
        assertTrue(CampBorder.inside(8, -8, 10, 0), "угол двора");
        assertTrue(CampBorder.inside(-8, 8, 10, 0), "угол двора");
        assertTrue(CampBorder.inside(10, 10, 10, 0), "угол забора");
    }

    @Test
    void cells_outside_the_fence_are_rejected() {
        assertFalse(CampBorder.inside(11, 0, 10, 0), "за забором");
        assertFalse(CampBorder.inside(0, -11, 10, 0), "за забором");
        assertFalse(CampBorder.inside(11, 11, 10, 0), "за углом забора");
    }

    @Test
    void inset_shrinks_the_square() {
        assertTrue(CampBorder.inside(9, 9, 10, 1), "внутри отступа");
        assertFalse(CampBorder.inside(10, 10, 10, 1), "сам забор при отступе");
    }

    @Test
    void territory_is_the_courtyard_plus_the_margin() {
        // Двор 10 и полоса 10: территория — квадрат со стороной 41 клетка.
        assertTrue(CampBorder.territory(0, 0, 10, 10), "центр");
        assertTrue(CampBorder.territory(10, 0, 10, 10), "забор");
        assertTrue(CampBorder.territory(20, 0, 10, 10), "край полосы за забором");
        assertTrue(CampBorder.territory(20, -20, 10, 10), "угол территории");
        assertFalse(CampBorder.territory(21, 0, 10, 10), "за территорией");
        assertFalse(CampBorder.territory(0, 21, 10, 10), "за территорией");
    }

    @Test
    void zero_margin_makes_territory_equal_to_the_courtyard() {
        assertTrue(CampBorder.territory(10, 10, 10, 0), "угол забора");
        assertFalse(CampBorder.territory(11, 0, 10, 0), "сразу за забором");
    }
}
