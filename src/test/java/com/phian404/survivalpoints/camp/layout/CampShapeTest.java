package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CampShapeTest {

    @Test
    void rectangle_has_four_walls_and_square_perimeter() {
        CampShape shape = CampShape.of(List.of(new CampShape.Rect(0, 0, 3, 2)));

        assertEquals(6, shape.cellCount(), "3x2 — шесть клеток");
        assertEquals(0, shape.minX());
        assertEquals(2, shape.maxX());
        assertEquals(0, shape.minZ());
        assertEquals(1, shape.maxZ());
        assertEquals(4, shape.segments().size(), "у прямоугольника четыре пролёта обвода");
        assertEquals(10, shape.perimeter(), "периметр 2*(3+2)");
        assertTrue(shape.contains(1, 1));
        assertFalse(shape.contains(3, 1), "за правым краем формы клеток нет");
    }

    @Test
    void l_shape_breaks_the_outline_into_seven_runs() {
        CampShape shape = CampShape.of(List.of(
                new CampShape.Rect(0, 0, 3, 1),
                new CampShape.Rect(0, 1, 1, 2)));

        assertEquals(5, shape.cellCount(), "L из пяти клеток");
        assertEquals(12, shape.perimeter(), "периметр полимино 4*5 - 2*4");
        assertEquals(6, shape.segments().size(), "изломы режут обвод на шесть пробегов");
        assertEquals(12, boundaryFaces(shape), "периметр совпадает с числом граней обвода");
    }

    @Test
    void every_segment_cell_faces_outside_the_shape() {
        CampShape shape = CampShape.of(List.of(
                new CampShape.Rect(0, 0, 4, 2),
                new CampShape.Rect(2, 2, 3, 2)));

        Set<String> seen = new HashSet<>();
        for (CampShape.Segment segment : shape.segments()) {
            for (int i = 0; i < segment.length(); i++) {
                int x = segment.xAt(i);
                int z = segment.zAt(i);
                assertTrue(shape.contains(x, z), "клетка обвода внутри формы: " + x + "," + z);
                assertFalse(shape.contains(x + segment.side().dx(), z + segment.side().dz()),
                        "за клеткой обвода " + x + "," + z + " наружу должна быть пустота");
                assertTrue(seen.add(segment.side() + ":" + x + ":" + z),
                        "грань посчитана дважды: " + x + "," + z);
            }
        }
        assertEquals(boundaryFaces(shape), shape.perimeter(), "обвод покрывает все грани");
    }

    @Test
    void gap_grows_rectangles_into_rectangles() {
        CampShape shape = CampShape.of(List.of(new CampShape.Rect(0, 0, 2, 2)));

        assertSame(shape, shape.withGap(0), "нулевой зазор возвращает ту же форму");
        CampShape grown = shape.withGap(2);

        assertEquals(-2, grown.minX());
        assertEquals(3, grown.maxX());
        assertEquals(-2, grown.minZ());
        assertEquals(3, grown.maxZ());
        assertEquals(36, grown.cellCount(), "6x6 клеток после зазора 2");
        assertEquals(4, grown.segments().size(), "зазор не ломает прямоугольник на ступени");
        assertEquals(24, grown.perimeter(), "периметр 2*(6+6)");
    }

    @Test
    void gap_closes_the_notch_of_a_step() {
        CampShape shape = CampShape.of(List.of(
                new CampShape.Rect(0, 0, 3, 1),
                new CampShape.Rect(0, 1, 1, 2)));
        CampShape grown = shape.withGap(1);

        assertTrue(grown.contains(1, 1), "клетка в ступени закрыта зазором");
        assertTrue(grown.contains(3, 0), "за правым краем формы появилась клетка зазора");
        assertEquals(grown.perimeter(), boundaryFaces(grown), "обвод и после зазора покрывает все грани");
    }

    @Test
    void empty_shape_is_rejected() {
        assertThrows(IllegalArgumentException.class, () -> CampShape.of(List.of()));
        assertThrows(IllegalArgumentException.class, () -> new CampShape.Rect(0, 0, 0, 2));
    }

    private static int boundaryFaces(CampShape shape) {
        int faces = 0;
        for (int x = shape.minX() - 1; x <= shape.maxX() + 1; x++) {
            for (int z = shape.minZ() - 1; z <= shape.maxZ() + 1; z++) {
                if (!shape.contains(x, z)) {
                    continue;
                }
                for (CampShape.Side side : CampShape.Side.values()) {
                    if (!shape.contains(x + side.dx(), z + side.dz())) {
                        faces++;
                    }
                }
            }
        }
        return faces;
    }
}
