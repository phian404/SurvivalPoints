package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Клетки панелей и проволоки по стенам квадратного двора.
 *
 * <p>Проверяются правила, на которых держится вид стены: панели не ложатся на
 * опоры и в проём, проволока южной стены обходит проём и поднятые опоры, а
 * северная идёт по всем клеткам. Лагерь обводится по форме застройки, и его
 * стену раскладывает {@link CampWallPlan}; здесь — общие правила клеток.
 */
class CampWallCellsTest {

    private static final int SIDE = 20;

    @Test
    void panels_never_cover_posts() {
        for (int seed = 0; seed < 5; seed++) {
            CampSpanLayout.Spans spans = CampSpanLayout.adaptive(SIDE, new int[] {0, SIDE},
                    new Random(seed));
            for (CampPerimeterLayout.Wall wall : CampPerimeterLayout.Wall.values()) {
                for (int i = 0; i <= SIDE; i++) {
                    if (CampPerimeterLayout.isWallPanelCell(i, SIDE, wall, spans)) {
                        assertFalse(spans.isPost(i),
                                "панель на опоре: стена " + wall + ", клетка " + i);
                    }
                }
            }
        }
    }

    @Test
    void panels_skip_gate_span() {
        CampSpanLayout.Spans spans = CampSpanLayout.uniform(SIDE, CampPerimeterLayout.POST_STEP);
        for (int i = 0; i <= SIDE; i++) {
            if (!CampPerimeterLayout.isGateSpan(i, SIDE)) {
                continue;
            }
            assertFalse(CampPerimeterLayout.isWallPanelCell(i, SIDE,
                    CampPerimeterLayout.Wall.SOUTH, spans), "панель в проёме ворот: " + i);
        }
    }

    @Test
    void south_wire_avoids_span_and_raised_posts() {
        CampSpanLayout.Spans spans = CampSpanLayout.uniform(SIDE, CampPerimeterLayout.POST_STEP);
        for (int i = 0; i <= SIDE; i++) {
            if (CampPerimeterLayout.isGateSpan(i, SIDE)
                    || CampPerimeterLayout.isGatePostCell(i, SIDE)) {
                assertFalse(CampPerimeterLayout.isWallWireCell(i, SIDE,
                        CampPerimeterLayout.Wall.SOUTH, spans),
                        "проволока на клетке ворот: " + i);
            }
        }
        int nearGate = 0;
        while (nearGate <= SIDE && (CampPerimeterLayout.isGateSpan(nearGate, SIDE)
                || CampPerimeterLayout.isGatePostCell(nearGate, SIDE))) {
            nearGate++;
        }
        assertTrue(CampPerimeterLayout.isWallWireCell(nearGate, SIDE,
                CampPerimeterLayout.Wall.SOUTH, spans), "вне ворот проволока должна идти");
    }

    @Test
    void north_wire_runs_over_every_cell() {
        CampSpanLayout.Spans spans = CampSpanLayout.uniform(SIDE, CampPerimeterLayout.POST_STEP);
        for (int i = 0; i <= SIDE; i++) {
            assertTrue(CampPerimeterLayout.isWallWireCell(i, SIDE,
                            CampPerimeterLayout.Wall.NORTH, spans),
                    "северная проволока идёт по всем клеткам, включая опоры: " + i);
        }
    }

    @Test
    void every_wall_has_panels_between_posts() {
        CampSpanLayout.Spans spans = CampSpanLayout.uniform(SIDE, CampPerimeterLayout.POST_STEP);
        for (CampPerimeterLayout.Wall wall : CampPerimeterLayout.Wall.values()) {
            boolean any = false;
            for (int i = 0; i <= SIDE; i++) {
                if (CampPerimeterLayout.isWallPanelCell(i, SIDE, wall, spans)) {
                    any = true;
                    break;
                }
            }
            assertTrue(any, "стена без панелей: " + wall);
        }
    }
}
