package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Раскладка периметра: опоры, проём ворот и квадрат вышки.
 *
 * <p>Числа берутся из констант раскладки, поэтому тест не разойдётся с кодом,
 * если шаг опор или габарит вышки поменяются.
 */
class CampPerimeterLayoutTest {

    /** Сторона периметра, на которой проверяются ворота. */
    private static final int SIDE = 20;

    @Test
    void posts_stand_every_step_from_the_corner() {
        List<Integer> posts = new ArrayList<>();
        for (int i = 0; i <= SIDE; i++) {
            if (CampPerimeterLayout.isPostCell(i)) {
                posts.add(i);
            }
        }
        assertEquals(SIDE / CampPerimeterLayout.POST_STEP + 1, posts.size(),
                "число опор на стене не совпадает со шагом");
        assertEquals(0, posts.get(0), "первая опора должна стоять в углу");
        assertEquals(SIDE, posts.get(posts.size() - 1), "последняя опора должна стоять в углу");
        for (int i = 1; i < posts.size(); i++) {
            assertEquals(CampPerimeterLayout.POST_STEP, posts.get(i) - posts.get(i - 1),
                    "между опорами должен быть ровно один шаг");
        }
        assertFalse(CampPerimeterLayout.isPostCell(CampPerimeterLayout.POST_STEP - 1),
                "клетка перед опорой не может быть опорой");
    }

    @Test
    void gate_span_is_centered_and_narrower_than_its_posts() {
        int center = SIDE / 2;
        List<Integer> span = new ArrayList<>();
        for (int i = 0; i <= SIDE; i++) {
            if (CampPerimeterLayout.isGateSpan(i, SIDE)) {
                span.add(i);
            }
        }
        assertEquals(3, span.size(), "проём ворот занимает три клетки");
        assertEquals(center - 1, span.get(0), "проём должен начинаться слева от центра");
        assertEquals(center + 1, span.get(span.size() - 1), "проём должен кончаться справа от центра");

        for (int i = 0; i <= SIDE; i++) {
            if (CampPerimeterLayout.isGatePostCell(i, SIDE)) {
                assertFalse(CampPerimeterLayout.isGateSpan(i, SIDE),
                        "опора ворот не может попадать внутрь проёма");
            }
        }
    }

    @Test
    void gate_posts_flank_the_span() {
        int center = SIDE / 2;
        int flank = 0;
        for (int i = 0; i <= SIDE; i++) {
            if (CampPerimeterLayout.isGatePostCell(i, SIDE)) {
                flank++;
                assertTrue(Math.abs(i - center) == 2, "опора ворот должна стоять в двух клетках от центра");
            }
        }
        assertEquals(2, flank, "проём обрамляют ровно две опоры");
    }

    @Test
    void watchtower_square_sits_in_the_corner() {
        int footprint = CampPerimeterLayout.WATCHTOWER_FOOTPRINT;
        int inside = 0;
        for (int lx = 0; lx <= SIDE; lx++) {
            for (int lz = 0; lz <= SIDE; lz++) {
                if (CampPerimeterLayout.isWatchtowerCell(lx, lz, SIDE)) {
                    inside++;
                }
            }
        }
        assertEquals(footprint * footprint, inside, "вышка должна занимать ровно свой квадрат");
        assertTrue(CampPerimeterLayout.isWatchtowerCell(0, SIDE, SIDE), "угол двора принадлежит вышке");
        assertFalse(CampPerimeterLayout.isWatchtowerCell(footprint, SIDE, SIDE),
                "клетка сразу за габаритом вышки уже не её");
        assertFalse(CampPerimeterLayout.isWatchtowerCell(0, SIDE - footprint, SIDE),
                "клетка на блок выше габарита уже не её");
    }
}
