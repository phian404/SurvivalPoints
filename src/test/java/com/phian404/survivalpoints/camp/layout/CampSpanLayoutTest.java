package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Пролёты между опорами: сумма, диапазон и жёсткие точки под раму ворот.
 */
class CampSpanLayoutTest {

    private static final int SIDE = 20;

    @Test
    void uniform_keeps_the_old_rhythm() {
        CampSpanLayout.Spans spans = CampSpanLayout.uniform(SIDE, CampPerimeterLayout.POST_STEP);
        assertEquals(SIDE / CampPerimeterLayout.POST_STEP + 1, spans.posts().length,
                "равномерная расстановка должна совпадать со старой");
        for (int interval : spans.intervals()) {
            assertEquals(CampPerimeterLayout.POST_STEP, interval, "шаг должен остаться прежним");
        }
    }

    @Test
    void adaptive_spans_fill_the_side_without_gaps() {
        for (int seed = 0; seed < 300; seed++) {
            CampSpanLayout.Spans spans = CampSpanLayout.adaptive(SIDE, new int[0], new Random(seed));
            int sum = 0;
            for (int interval : spans.intervals()) {
                sum += interval;
            }
            assertEquals(SIDE, sum, "сумма пролётов на сиде " + seed + " не равна стороне");
            assertEquals(0, spans.posts()[0], "первая опора стоит в углу");
            assertEquals(SIDE, spans.posts()[spans.posts().length - 1], "последняя опора стоит в углу");
            for (int interval : spans.intervals()) {
                assertTrue(interval > 0, "пролёт не может быть нулевым");
            }
        }
    }

    @Test
    void adaptive_spans_prefer_the_allowed_range() {
        int inRange = 0;
        int total = 0;
        for (int seed = 0; seed < 300; seed++) {
            for (int interval : CampSpanLayout.adaptive(SIDE, new int[0], new Random(seed)).intervals()) {
                total++;
                if (interval >= CampSpanLayout.MIN_INTERVAL && interval <= CampSpanLayout.MAX_INTERVAL) {
                    inRange++;
                }
            }
        }
        assertTrue(inRange >= total * 9 / 10,
                "почти все пролёты должны попадать в набор, а вышло " + inRange + " из " + total);
    }

    @Test
    void gate_frame_cells_stay_posts() {
        int[] gateFrame = {SIDE / 2 - 2, SIDE / 2 + 2};
        for (int seed = 0; seed < 300; seed++) {
            CampSpanLayout.Spans spans = CampSpanLayout.adaptive(SIDE, gateFrame, new Random(seed));
            assertTrue(spans.isPost(gateFrame[0]), "опора рамы ворот пропала на сиде " + seed);
            assertTrue(spans.isPost(gateFrame[1]), "опора рамы ворот пропала на сиде " + seed);
        }
    }

    @Test
    void same_seed_gives_the_same_wall() {
        CampSpanLayout.Spans first = CampSpanLayout.adaptive(SIDE, new int[0], new Random(77));
        CampSpanLayout.Spans second = CampSpanLayout.adaptive(SIDE, new int[0], new Random(77));
        assertEquals(first, second, "один сид должен давать одну и ту же расстановку");
    }

    @Test
    void panels_never_sit_on_a_post() {
        CampSpanLayout.Spans spans = CampSpanLayout.adaptive(SIDE, new int[0], new Random(5));
        for (int cell : spans.panelCells()) {
            assertFalse(spans.isPost(cell), "клетка панели не может быть опорой: " + cell);
        }
        assertEquals(SIDE + 1 - spans.posts().length, spans.panelCells().length,
                "панели занимают все клетки, кроме опор");
    }
}
