package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Клетки панелей и проволоки по стенам периметра.
 *
 * <p>Проверяются правила, на которых держится вид стены: панели не ложатся на
 * опоры и в проём, проволока южной стены обходит проём и поднятые опоры, а
 * северная идёт по всем клеткам, кроме вышки.
 */
class CampWallCellsTest {

    private static final int SIDE = 20;

    @Test
    void panels_never_cover_posts() {
        for (CampPerimeterLayout.Wall wall : CampPerimeterLayout.Wall.values()) {
            for (int i = 0; i <= SIDE; i++) {
                if (CampPerimeterLayout.isWallPanelCell(i, SIDE, wall)) {
                    assertFalse(CampPerimeterLayout.isPostCell(i),
                            "панель на опоре: стена " + wall + ", клетка " + i);
                }
            }
        }
    }

    @Test
    void panels_skip_watchtower_and_gate() {
        for (int i = 0; i <= SIDE; i++) {
            if (CampPerimeterLayout.isWatchtowerCell(i, 0, SIDE)) {
                assertFalse(CampPerimeterLayout.isWallPanelCell(i, SIDE,
                        CampPerimeterLayout.Wall.NORTH), "панель внутри вышки: " + i);
            }
            if (CampPerimeterLayout.isWatchtowerCell(i, SIDE, SIDE)) {
                assertFalse(CampPerimeterLayout.isWallPanelCell(i, SIDE,
                        CampPerimeterLayout.Wall.SOUTH), "панель внутри вышки у ворот: " + i);
            }
            if (CampPerimeterLayout.isGateSpan(i, SIDE)) {
                assertFalse(CampPerimeterLayout.isWallPanelCell(i, SIDE,
                        CampPerimeterLayout.Wall.SOUTH), "панель в проёме ворот: " + i);
            }
        }
    }

    @Test
    void south_wire_avoids_span_and_raised_posts() {
        for (int i = 0; i <= SIDE; i++) {
            if (CampPerimeterLayout.isGateSpan(i, SIDE)
                    || CampPerimeterLayout.isGatePostCell(i, SIDE)) {
                assertFalse(CampPerimeterLayout.isWallWireCell(i, SIDE,
                        CampPerimeterLayout.Wall.SOUTH),
                        "проволока на клетке ворот: " + i);
            }
        }
        int center = SIDE / 2;
        assertTrue(CampPerimeterLayout.isWallWireCell(center - 3, SIDE,
                CampPerimeterLayout.Wall.SOUTH), "рядом с воротами проволока должна идти");
    }

    @Test
    void north_wire_runs_over_posts_but_not_over_watchtower() {
        for (int i = 0; i <= SIDE; i++) {
            assertEquals(!CampPerimeterLayout.isWatchtowerCell(i, 0, SIDE),
                    CampPerimeterLayout.isWallWireCell(i, SIDE, CampPerimeterLayout.Wall.NORTH),
                    "северная проволока должна идти по всем клеткам, кроме вышки: " + i);
        }
        assertTrue(CampPerimeterLayout.isWallWireCell(0, SIDE, CampPerimeterLayout.Wall.NORTH),
                "проволока замыкается на угловой опоре");
    }

    @Test
    void every_wall_has_panels_between_posts() {
        for (CampPerimeterLayout.Wall wall : CampPerimeterLayout.Wall.values()) {
            boolean any = false;
            for (int i = 0; i <= SIDE; i++) {
                if (CampPerimeterLayout.isWallPanelCell(i, SIDE, wall)) {
                    any = true;
                    break;
                }
            }
            assertTrue(any, "стена без панелей: " + wall);
        }
    }
}
