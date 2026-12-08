package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ряды палаток проулка и их направление.
 *
 * <p>Крайние палатки трёхрядного ряда должны смотреть поперёк проулка на
 * противоположный ряд, а не по диагонали на общую точку ствола. Тест держит
 * деление на ряды: западный ряд смотрит на восток, восточный — на запад.
 */
class CampTentBlockTest {

    private static final int X0 = 10;

    @Test
    void all_western_tents_are_on_the_left_of_the_trunk() {
        List<int[]> tents = CampTentBlock.tents(X0, 0);
        // первые три палатки — западный ряд (x0+2)
        for (int i = 0; i < 3; i++) {
            assertTrue(CampTentBlock.westRow(tents.get(i)[0], X0),
                    "палатка " + i + " западного ряда");
        }
    }

    @Test
    void both_eastern_tents_are_on_the_right_of_the_trunk() {
        List<int[]> tents = CampTentBlock.tents(X0, 0);
        // последние две — восточный ряд (x0+6)
        for (int i = 3; i < 5; i++) {
            assertFalse(CampTentBlock.westRow(tents.get(i)[0], X0),
                    "палатка " + i + " восточного ряда");
        }
    }

    @Test
    void trunk_is_the_boundary_between_rows() {
        assertTrue(CampTentBlock.westRow(CampTentBlock.trunkX(X0) - 1, X0));
        assertFalse(CampTentBlock.westRow(CampTentBlock.trunkX(X0) + 1, X0));
    }

    @Test
    void each_row_keeps_its_own_column() {
        List<int[]> tents = CampTentBlock.tents(X0, 0);
        assertEquals(X0 + 2, tents.get(0)[0]);
        assertEquals(X0 + 2, tents.get(1)[0]);
        assertEquals(X0 + 2, tents.get(2)[0]);
        assertEquals(X0 + 6, tents.get(3)[0]);
        assertEquals(X0 + 6, tents.get(4)[0]);
    }
}
