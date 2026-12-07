package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Дорожки двора: непрерывность отрезков и попадание во вход фермы.
 *
 * <p>Проверяется рисунок, а не блоки: отрезок от ворот должен доходить до
 * строки радио без разрывов, поворот — идти ровно двумя строками, а последний
 * отрезок — заканчиваться на входе фермы и не залезать в её габарит выше.
 */
class CampPathLayoutTest {

    private static final int RADIUS = 8;
    private static final int SIDE = RADIUS * 2;
    private static final int GATE_X = RADIUS;
    private static final int HEART_Z = RADIUS + 1;
    private static final int FARM_X = RADIUS + 1;
    private static final int FARM_Z = 11;

    @Test
    void gate_segment_reaches_heart_ring_without_gaps() {
        List<CampPathLayout.Cell> cells = CampPathLayout.gateToHeart(GATE_X, SIDE, HEART_Z);
        assertEquals(SIDE - HEART_Z + 1, cells.size(),
                "дорожка в одну клетку: по клетке на строку, начиная со строки ворот");
        Set<Integer> rows = new HashSet<>();
        for (CampPathLayout.Cell cell : cells) {
            assertEquals(GATE_X, cell.x(), "дорожка ушла с оси ворот: " + cell);
            rows.add(cell.z());
        }
        assertEquals(SIDE - HEART_Z + 1, rows.size(), "в отрезке не должно быть пропущенных строк");
        assertTrue(rows.contains(SIDE), "дорожка должна начинаться под створкой калитки");
        assertTrue(rows.contains(HEART_Z), "дорожка должна доходить до строки радио");
    }

    @Test
    void farm_spur_turns_on_the_row_in_front_of_the_entrance() {
        List<CampPathLayout.Cell> cells = CampPathLayout.gateToFarmEntrance(GATE_X, FARM_X,
                SIDE, FARM_Z);
        int row = FARM_Z + CampPathLayout.FARM_ENTRANCE_OFFSET;
        int turnCells = 0;
        for (CampPathLayout.Cell cell : cells) {
            assertTrue(cell.z() >= row, "дорожка ушла севернее строки перед входом: " + cell);
            if (cell.z() == row) {
                turnCells++;
            } else {
                assertEquals(GATE_X, cell.x(), "вертикальная часть ушла с колонки ворот: " + cell);
            }
        }
        assertEquals(Math.abs(FARM_X - GATE_X) + 1, turnCells,
                "поворот должен идти одной строкой от колонки ворот до оси фермы");
    }

    @Test
    void approach_outside_is_three_wide_and_starts_behind_the_gate() {
        List<CampPathLayout.Cell> cells = CampPathLayout.approachOutside(GATE_X, SIDE, 3);
        assertEquals(3 * 3, cells.size(), "подход: три клетки в ширину на три строки");
        Set<Integer> rows = new HashSet<>();
        for (CampPathLayout.Cell cell : cells) {
            assertTrue(cell.x() >= GATE_X - 1 && cell.x() <= GATE_X + 1,
                    "подход шире трёх клеток: " + cell);
            assertTrue(cell.z() > SIDE, "подход должен лежать снаружи двора: " + cell);
            rows.add(cell.z());
        }
        assertEquals(3, rows.size(), "подход должен занимать ровно три строки");
    }

    @Test
    void farm_spur_ends_before_the_module_and_joins_the_gate_path() {
        List<CampPathLayout.Cell> cells = CampPathLayout.gateToFarmEntrance(GATE_X, FARM_X,
                SIDE, FARM_Z);
        assertFalse(cells.isEmpty(), "отрезок к ферме не должен быть пустым");
        CampPathLayout.Cell last = cells.get(cells.size() - 1);
        assertEquals(FARM_X, last.x(), "дорожка должна выйти на ось фермы");
        assertEquals(FARM_Z + CampPathLayout.FARM_ENTRANCE_OFFSET, last.z(),
                "дорожка должна встать вплотную к южному входу фермы");
        for (CampPathLayout.Cell cell : cells) {
            boolean inside = Math.abs(cell.x() - FARM_X) <= 2 && Math.abs(cell.z() - FARM_Z) <= 2;
            assertFalse(inside, "дорожка не должна заходить в слот фермы 5×5: " + cell);
        }
        Set<String> gateCells = new HashSet<>();
        for (CampPathLayout.Cell cell : CampPathLayout.gateToHeart(GATE_X, SIDE, HEART_Z)) {
            gateCells.add(cell.x() + "," + cell.z());
        }
        boolean joined = false;
        for (CampPathLayout.Cell cell : cells) {
            if (gateCells.contains(cell.x() + "," + cell.z())) {
                joined = true;
                break;
            }
        }
        assertTrue(joined, "ответвление должно начинаться на уже проложенной дорожке от ворот");
    }

    @Test
    void heart_path_joins_the_tent_trunk_below_the_plaza() {
        for (int tentX : new int[]{1, 16}) {
            for (int heartX : new int[]{12, 13}) {
                int tentZ = 7;
                int heartZ = heartX + 1;
                List<CampPathLayout.Cell> cells =
                        CampPathLayout.heartToTents(heartX, heartZ, tentX, tentZ);
                assertFalse(cells.isEmpty(), "дорожка к палаткам пуста");
                Set<String> seen = new HashSet<>();
                for (CampPathLayout.Cell cell : cells) {
                    assertTrue(seen.add(cell.x() + "," + cell.z()),
                            "клетка дорожки повторяется: " + cell);
                }
                CampPathLayout.Cell last = cells.get(cells.size() - 1);
                assertEquals(CampTentBlock.trunkX(tentX), last.x(),
                        "дорожка должна встать на колонку ствола проулка");
                assertEquals(tentZ + CampTentBlock.HEIGHT, last.z(),
                        "дорожка должна подойти к стволу строкой под плацем");
                int half = CampTentBlock.TENT_SPAN / 2;
                for (int[] tent : CampTentBlock.tents(tentX, tentZ)) {
                    for (int dx = -half; dx <= half; dx++) {
                        for (int dz = -half; dz <= half; dz++) {
                            assertFalse(seen.contains((tent[0] + dx) + "," + (tent[1] + dz)),
                                    "дорожка легла под полог палатки: "
                                            + (tent[0] + dx) + "," + (tent[1] + dz));
                        }
                    }
                }
            }
        }
    }
}
