package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Клетки спавна жителей: внутри двора и у своих мест.
 *
 * <p>Проверяется главное свойство раскладки — базовая клетка каждого жителя
 * лежит внутри двора ({@code 0..2*radius}), иначе спавн уходит за стену и
 * безопасное место ищется уже снаружи лагеря.
 */
class CampPopulationLayoutTest {

    /** Радиусы, которые планировщик выдаёт на практике. */
    private static final int[] RADII = {6, 7, 8, 9, 10, 12};

    @Test
    void every_cell_stays_inside_the_courtyard() {
        for (int radius : RADII) {
            assertInside(CampPopulationLayout.leaderCell(radius), radius, "лидер");
            assertInside(CampPopulationLayout.farmerCell(radius), radius, "фермер");
            assertInside(CampPopulationLayout.guardCell(radius), radius, "страж");
            CampPopulationLayout.Cell[] survivors = CampPopulationLayout.survivorCells(radius);
            for (int i = 0; i < survivors.length; i++) {
                assertInside(survivors[i], radius, "выживший " + i);
            }
        }
    }

    @Test
    void roles_keep_their_places() {
        int radius = 8;
        CampPopulationLayout.Cell leader = CampPopulationLayout.leaderCell(radius);
        CampPopulationLayout.Cell guard = CampPopulationLayout.guardCell(radius);
        CampPopulationLayout.Cell farmer = CampPopulationLayout.farmerCell(radius);

        assertTrue(leader.z() > radius, "лидер стоит ближе к дальней стене");
        assertTrue(guard.z() > leader.z(), "страж стоит ближе к воротам, чем лидер");
        assertEquals(radius, guard.x(), "страж стоит по центру ворот");
        assertTrue(farmer.x() > radius, "фермер стоит на восточной половине двора");
    }

    @Test
    void survivor_cells_are_distinct() {
        for (int radius : RADII) {
            CampPopulationLayout.Cell[] survivors = CampPopulationLayout.survivorCells(radius);
            assertEquals(2, survivors.length, "клеток под выживших должно быть две");
            assertTrue(!survivors[0].equals(survivors[1]),
                    "выжившие не должны появляться в одной клетке");
        }
    }

    private static void assertInside(CampPopulationLayout.Cell cell, int radius, String role) {
        assertTrue(cell.inside(radius),
                role + " появляется вне двора: " + cell + " при радиусе " + radius);
    }
}
