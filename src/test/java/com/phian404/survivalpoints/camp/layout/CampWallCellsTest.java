package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import java.util.Set;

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

    private static final CampWatchtowerLayout TOWER =
            CampWatchtowerLayout.choose(SIDE, Set.of(), 7L);

    @Test
    void panels_never_cover_posts() {
        for (CampPerimeterLayout.Wall wall : CampPerimeterLayout.Wall.values()) {
            for (int i = 0; i <= SIDE; i++) {
                if (CampPerimeterLayout.isWallPanelCell(i, SIDE, wall, TOWER)) {
                    assertFalse(CampPerimeterLayout.isPostCell(i),
                            "панель на опоре: стена " + wall + ", клетка " + i);
                }
            }
        }
    }

    @Test
    void panels_skip_watchtower_and_gate() {
        for (CampPerimeterLayout.Wall wall : CampPerimeterLayout.Wall.values()) {
            for (int i = 0; i <= SIDE; i++) {
                if (TOWER.onWall(wall, i)) {
                    assertFalse(CampPerimeterLayout.isWallPanelCell(i, SIDE, wall, TOWER),
                            "панель внутри вышки: стена " + wall + ", клетка " + i);
                }
                if (wall == CampPerimeterLayout.Wall.SOUTH && CampPerimeterLayout.isGateSpan(i, SIDE)) {
                    assertFalse(CampPerimeterLayout.isWallPanelCell(i, SIDE, wall, TOWER),
                            "панель в проёме ворот: " + i);
                }
            }
        }
    }

    @Test
    void south_wire_avoids_span_and_raised_posts() {
        for (int i = 0; i <= SIDE; i++) {
            if (CampPerimeterLayout.isGateSpan(i, SIDE)
                    || CampPerimeterLayout.isGatePostCell(i, SIDE)) {
                assertFalse(CampPerimeterLayout.isWallWireCell(i, SIDE,
                        CampPerimeterLayout.Wall.SOUTH, TOWER),
                        "проволока на клетке ворот: " + i);
            }
        }
        int nearGate = 0;
        while (nearGate <= SIDE && (CampPerimeterLayout.isGateSpan(nearGate, SIDE)
                || CampPerimeterLayout.isGatePostCell(nearGate, SIDE)
                || TOWER.onWall(CampPerimeterLayout.Wall.SOUTH, nearGate))) {
            nearGate++;
        }
        assertTrue(CampPerimeterLayout.isWallWireCell(nearGate, SIDE,
                CampPerimeterLayout.Wall.SOUTH, TOWER), "вне ворот и вышки проволока должна идти");
    }

    @Test
    void north_wire_runs_over_posts_but_not_over_watchtower() {
        for (int i = 0; i <= SIDE; i++) {
            assertEquals(!TOWER.onWall(CampPerimeterLayout.Wall.NORTH, i),
                    CampPerimeterLayout.isWallWireCell(i, SIDE, CampPerimeterLayout.Wall.NORTH, TOWER),
                    "северная проволока должна идти по всем клеткам, кроме вышки: " + i);
        }
        int free = 0;
        while (free <= SIDE && TOWER.onWall(CampPerimeterLayout.Wall.NORTH, free)) {
            free++;
        }
        assertTrue(free <= SIDE, "северная стена вся занята вышкой");
        assertTrue(CampPerimeterLayout.isWallWireCell(free, SIDE,
                        CampPerimeterLayout.Wall.NORTH, TOWER),
                "проволока идёт вне вышки: клетка " + free);
    }

    @Test
    void every_wall_has_panels_between_posts() {
        for (CampPerimeterLayout.Wall wall : CampPerimeterLayout.Wall.values()) {
            boolean any = false;
            for (int i = 0; i <= SIDE; i++) {
                if (CampPerimeterLayout.isWallPanelCell(i, SIDE, wall, TOWER)) {
                    any = true;
                    break;
                }
            }
            assertTrue(any, "стена без панелей: " + wall);
        }
    }
}
