package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Раскладка периметра: опоры, проём ворот и квадрат вышки в стене.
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
    void watchtower_square_stands_in_a_wall_line() {
        CampWatchtowerLayout tower = CampWatchtowerLayout.choose(SIDE, Set.of(), 3L);
        int inside = 0;
        for (int lx = 0; lx <= SIDE; lx++) {
            for (int lz = 0; lz <= SIDE; lz++) {
                if (tower.covers(lx, lz)) {
                    inside++;
                }
            }
        }
        assertEquals(CampWatchtowerLayout.FOOTPRINT * CampWatchtowerLayout.FOOTPRINT, inside,
                "вышка занимает ровно свой квадрат внутри двора");
        int covered = 0;
        for (int i = 0; i <= SIDE; i++) {
            if (tower.onWall(tower.wall(), i)) {
                covered++;
            }
        }
        assertEquals(CampWatchtowerLayout.FOOTPRINT, covered,
                "в своей стене вышка закрывает ровно пять клеток забора");
    }

    @Test
    void posts_next_to_the_watchtower_are_dropped_and_stay_panelled() {
        CampWatchtowerLayout tower = CampWatchtowerLayout.choose(SIDE, Set.of(), 3L);
        CampSpanLayout.Spans spans = CampSpanLayout.uniform(SIDE, CampPerimeterLayout.POST_STEP);
        CampSpanLayout.Spans wall = CampPerimeterLayout.spansForWall(spans, tower.wall(), tower);

        CampPerimeterLayout.Wall other = tower.wall() == CampPerimeterLayout.Wall.NORTH
                ? CampPerimeterLayout.Wall.SOUTH : CampPerimeterLayout.Wall.NORTH;
        assertEquals(spans, CampPerimeterLayout.spansForWall(spans, other, tower),
                "чужие стены вышка не трогает");
        assertEquals(0, wall.posts()[0], "угловая опора остаётся на месте");
        assertEquals(SIDE, wall.posts()[wall.posts().length - 1],
                "угловая опора остаётся на месте");
        for (int post : wall.posts()) {
            assertFalse(tower.onWall(tower.wall(), post - 1) || tower.onWall(tower.wall(), post + 1),
                    "опора не может стоять вплотную к ноге вышки: " + post);
        }
        for (int post : spans.posts()) {
            if (wall.isPost(post) || tower.onWall(tower.wall(), post)) {
                continue;
            }
            assertTrue(CampPerimeterLayout.isWallPanelCell(post, SIDE, tower.wall(), spans, tower),
                    "клетка снятой опоры должна стать панельной: " + post);
        }
    }
}
