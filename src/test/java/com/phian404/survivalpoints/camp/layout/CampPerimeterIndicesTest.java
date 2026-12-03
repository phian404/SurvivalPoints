package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Списки клеток периметра: опоры стен и клетки проёма ворот.
 *
 * <p>Проверяется то, на чём держится постановка блоков: углы ставятся один
 * раз, внутренние опоры не дублируют углы, опоры проёма стоят вне проёма, а
 * проволока проходит через все три клетки проёма.
 */
class CampPerimeterIndicesTest {

    private static final int SIDE = 20;

    @Test
    void outer_posts_cover_corners_and_do_not_repeat() {
        int[] posts = CampPerimeterLayout.outerPostIndices(SIDE);
        assertEquals(0, posts[0], "северная и южная стены начинаются с угла");
        assertEquals(SIDE, posts[posts.length - 1], "и заканчиваются углом");
        Set<Integer> unique = new HashSet<>();
        for (int post : posts) {
            assertTrue(unique.add(post), "опора повторяется: " + post);
            assertTrue(CampPerimeterLayout.isPostCell(post), "опора стоит не по шагу: " + post);
        }
    }

    @Test
    void inner_posts_skip_both_corners() {
        int[] posts = CampPerimeterLayout.innerPostIndices(SIDE);
        for (int post : posts) {
            assertTrue(post > 0 && post < SIDE, "внутренняя опора не может быть углом: " + post);
            assertTrue(CampPerimeterLayout.isPostCell(post), "опора стоит не по шагу: " + post);
        }
        assertEquals(CampPerimeterLayout.outerPostIndices(SIDE).length - 2, posts.length,
                "внутренних опор на две меньше, чем с углами");
    }

    @Test
    void gate_posts_and_blind_panels_do_not_overlap() {
        int[] posts = CampPerimeterLayout.gatePostIndices(SIDE);
        int[] blind = CampPerimeterLayout.gateBlindIndices(SIDE);
        for (int post : posts) {
            for (int panel : blind) {
                assertTrue(post != panel, "опора и глухая панель в одной клетке: " + post);
            }
            assertFalse(CampPerimeterLayout.isGateSpan(post, SIDE),
                    "опора не должна попадать в проём: " + post);
        }
        for (int panel : blind) {
            assertTrue(CampPerimeterLayout.isGateSpan(panel, SIDE),
                    "глухая панель должна стоять в проёме: " + panel);
        }
    }

    @Test
    void wire_span_covers_every_gate_cell() {
        int[] span = CampPerimeterLayout.gateSpanIndices(SIDE);
        int[] blind = CampPerimeterLayout.gateBlindIndices(SIDE);
        assertEquals(3, span.length, "проволока идёт по всем трём клеткам проёма");
        for (int panel : blind) {
            assertTrue(contains(span, panel), "глухая панель вне проволоки: " + panel);
        }
        assertTrue(CampPerimeterLayout.isGateSpan(span[1], SIDE),
                "средняя клетка проволоки должна быть клеткой проёма");
    }

    private static boolean contains(int[] values, int value) {
        for (int current : values) {
            if (current == value) {
                return true;
            }
        }
        return false;
    }
}
