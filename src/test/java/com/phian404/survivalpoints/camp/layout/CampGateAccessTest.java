package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Коридор подхода к воротам: глубина, ширина и независимость от направления.
 *
 * <p>Коридор задан проекциями на направление ворот, поэтому у всех четырёх
 * направлений набор относительных клеток должен совпадать — это и проверяется.
 */
class CampGateAccessTest {

    private static final int HALF_WIDTH = 1;
    private static final int MARGIN = 3;

    @Test
    void corridor_starts_outside_the_gate_and_ends_at_margin() {
        // Ворота смотрят на юг: шаг (0, +1).
        assertFalse(CampPerimeterLayout.isGateAccessCell(10, 10, 0, 1, HALF_WIDTH, MARGIN, 10, 10),
                "клетка ворот в коридор не входит");
        assertTrue(CampPerimeterLayout.isGateAccessCell(10, 10, 0, 1, HALF_WIDTH, MARGIN, 10, 11),
                "первая клетка за воротами входит в коридор");
        assertTrue(CampPerimeterLayout.isGateAccessCell(10, 10, 0, 1, HALF_WIDTH, MARGIN, 10, 13),
                "последняя клетка на глубине margin входит в коридор");
        assertFalse(CampPerimeterLayout.isGateAccessCell(10, 10, 0, 1, HALF_WIDTH, MARGIN, 10, 14),
                "за глубиной коридора клетка не входит");
        assertFalse(CampPerimeterLayout.isGateAccessCell(10, 10, 0, 1, HALF_WIDTH, MARGIN, 10, 9),
                "за воротами внутрь двора коридора нет");
    }

    @Test
    void corridor_is_as_wide_as_half_width_on_both_sides() {
        for (int side = -HALF_WIDTH; side <= HALF_WIDTH; side++) {
            assertTrue(CampPerimeterLayout.isGateAccessCell(10, 10, 0, 1, HALF_WIDTH, MARGIN,
                    10 + side, 11), "клетка в пределах полуширины должна входить: " + side);
        }
        assertFalse(CampPerimeterLayout.isGateAccessCell(10, 10, 0, 1, HALF_WIDTH, MARGIN,
                10 + HALF_WIDTH + 1, 11), "за полушириной клетка не входит");
        assertFalse(CampPerimeterLayout.isGateAccessCell(10, 10, 0, 1, HALF_WIDTH, MARGIN,
                10 - HALF_WIDTH - 1, 11), "за полушириной клетка не входит");
    }

    @Test
    void corridor_shape_does_not_depend_on_facing() {
        Set<String> south = offsets(0, 1);
        assertEquals(rotate(south), offsets(1, 0), "коридор на восток — поворот южного на 90°");
        assertEquals(rotate(rotate(south)), offsets(0, -1), "коридор на север — поворот южного на 180°");
        assertEquals(rotate(rotate(rotate(south))), offsets(-1, 0), "коридор на запад — поворот южного на 270°");

        int expected = (HALF_WIDTH * 2 + 1) * MARGIN;
        assertEquals(expected, south.size(), "коридор должен занимать ровно (2*halfWidth+1)*margin клеток");
    }

    /** Поворот клетки на 90° по часовой стрелке: (x, z) → (z, -x). */
    private static Set<String> rotate(Set<String> cells) {
        Set<String> rotated = new HashSet<>();
        for (String cell : cells) {
            String[] parts = cell.split(",");
            int dx = Integer.parseInt(parts[0]);
            int dz = Integer.parseInt(parts[1]);
            rotated.add(dz + "," + -dx);
        }
        return rotated;
    }

    private static Set<String> offsets(int faceStepX, int faceStepZ) {
        Set<String> cells = new HashSet<>();
        for (int dx = -MARGIN - 1; dx <= MARGIN + 1; dx++) {
            for (int dz = -MARGIN - 1; dz <= MARGIN + 1; dz++) {
                if (CampPerimeterLayout.isGateAccessCell(0, 0, faceStepX, faceStepZ,
                        HALF_WIDTH, MARGIN, dx, dz)) {
                    cells.add(dx + "," + dz);
                }
            }
        }
        return cells;
    }
}
