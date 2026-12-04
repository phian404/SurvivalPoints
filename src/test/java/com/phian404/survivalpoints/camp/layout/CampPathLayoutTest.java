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

    private static final int RADIUS = 9;
    private static final int SIDE = RADIUS * 2;
    private static final int GATE_X = RADIUS;
    private static final int RADIO_X = RADIUS;
    private static final int RADIO_Z = RADIUS + 2;
    private static final int FARM_X = RADIUS * 2 - 5;
    private static final int FARM_Z = 5;

    @Test
    void gate_segment_reaches_radio_without_gaps() {
        List<CampPathLayout.Cell> cells = CampPathLayout.gateToRadio(GATE_X, SIDE, RADIO_Z);
        assertEquals(SIDE - RADIO_Z, cells.size(),
                "дорожка в одну клетку: по клетке на строку");
        Set<Integer> rows = new HashSet<>();
        for (CampPathLayout.Cell cell : cells) {
            assertEquals(GATE_X, cell.x(), "дорожка ушла с оси ворот: " + cell);
            rows.add(cell.z());
        }
        assertEquals(SIDE - RADIO_Z, rows.size(), "в отрезке не должно быть пропущенных строк");
        assertTrue(rows.contains(SIDE - 1), "дорожка должна начинаться у ворот");
        assertTrue(rows.contains(RADIO_Z), "дорожка должна доходить до строки радио");
    }

    @Test
    void turn_segment_is_one_row_wide() {
        List<CampPathLayout.Cell> cells = CampPathLayout.radioToFarm(RADIO_X, FARM_X, RADIO_Z);
        assertEquals(FARM_X - RADIO_X + 1, cells.size(),
                "поворот должен идти одной строкой на всю длину");
        for (CampPathLayout.Cell cell : cells) {
            assertEquals(RADIO_Z, cell.z(), "клетка поворота вышла на другую строку: " + cell);
            assertTrue(cell.x() >= RADIO_X && cell.x() <= FARM_X,
                    "клетка поворота вышла за пределы оси: " + cell);
        }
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
    void farm_spur_ends_at_entrance_and_misses_the_footprint() {
        List<CampPathLayout.Cell> cells = CampPathLayout.radioToFarmEntrance(FARM_X, RADIO_Z, FARM_Z);
        int entranceZ = FARM_Z + CampPathLayout.FARM_ENTRANCE_OFFSET;
        assertFalse(cells.isEmpty(), "отрезок к ферме не должен быть пустым");
        int lastZ = cells.get(cells.size() - 1).z();
        assertEquals(entranceZ, lastZ, "дорожка должна заканчиваться на входе фермы");
        for (CampPathLayout.Cell cell : cells) {
            assertTrue(cell.x() == FARM_X || cell.x() == FARM_X - 1,
                    "дорожка ушла с оси фермы: " + cell);
            assertTrue(cell.z() <= RADIO_Z - 1, "дорожка не должна залезать на строки поворота");
        }
        assertTrue(entranceZ > FARM_Z, "вход фермы должен быть южнее её центра");
    }

    @Test
    void segments_join_at_the_radio_rows() {
        List<CampPathLayout.Cell> gate = CampPathLayout.gateToRadio(GATE_X, SIDE, RADIO_Z);
        List<CampPathLayout.Cell> turn = CampPathLayout.radioToFarm(RADIO_X, FARM_X, RADIO_Z);
        Set<String> gateCells = new HashSet<>();
        for (CampPathLayout.Cell cell : gate) {
            gateCells.add(cell.x() + "," + cell.z());
        }
        boolean joined = false;
        for (CampPathLayout.Cell cell : turn) {
            if (gateCells.contains(cell.x() + "," + cell.z())) {
                joined = true;
                break;
            }
        }
        assertTrue(joined, "поворот должен начинаться на уже проложенной клетке");
    }
}
