package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CampWallPlanTest {

    @Test
    void corners_carry_posts_and_every_panel_faces_out() {
        CampShape shape = CampShape.of(List.of(new CampShape.Rect(0, 0, 3, 12)));
        CampWallPlan wall = CampWallPlan.of(shape, new Random(1));

        assertTrue(wall.isPost(0, 0), "северо-западный угол — опора");
        assertTrue(wall.isPost(2, 0), "северо-восточный угол — опора");
        assertTrue(wall.isPost(0, 11), "юго-западный угол — опора");
        assertTrue(wall.isPost(2, 11), "юго-восточный угол — опора");

        for (int[] panel : wall.panels()) {
            assertFalse(wall.isPost(panel[0], panel[1]), "панель не может стоять на опоре");
            assertNotNull(wall.sideOf(panel[0], panel[1]), "у панели есть сторона наружу");
        }
        for (int[] wire : wall.wires()) {
            assertTrue(wall.isPanel(wire[0], wire[1]), "проволока идёт над панелью");
        }
    }

    @Test
    void posts_stay_within_the_span_range_on_open_sides() {
        CampShape shape = CampShape.of(List.of(new CampShape.Rect(0, 0, 13, 9)));
        CampWallPlan wall = CampWallPlan.of(shape, new Random(2));

        for (CampShape.Segment segment : shape.segments()) {
            List<Integer> posts = new ArrayList<>();
            for (int i = 0; i < segment.length(); i++) {
                if (wall.isPost(segment.xAt(i), segment.zAt(i))) {
                    posts.add(i);
                }
            }
            assertEquals(0, posts.get(0), "отрезок начинается с опоры");
            assertEquals(segment.length() - 1, posts.get(posts.size() - 1),
                    "и заканчивается опорой");
            if (posts.size() == 2) {
                // Короткий отрезок не делится на пролёты 5–6 клеток: он идёт
                // одним пролётом, сумма важнее ритма.
                continue;
            }
            for (int i = 1; i < posts.size(); i++) {
                int gap = posts.get(i) - posts.get(i - 1);
                assertTrue(gap <= CampSpanLayout.MAX_INTERVAL, "пролёт не длиннее максимума: " + gap);
                assertTrue(gap >= 2, "опоры не стоят клетка к клетке: " + gap);
            }
        }
    }

    @Test
    void gate_takes_the_middle_of_the_longest_segment() {
        CampShape shape = CampShape.of(List.of(new CampShape.Rect(0, 0, 3, 12)));
        CampWallPlan wall = CampWallPlan.of(shape, new Random(3));

        CampWallPlan.Gate gate = wall.gate();
        assertNotNull(gate, "на длинном отрезке есть ворота");
        assertEquals(12, gate.segment().length(), "ворота на самом длинном отрезке");
        assertEquals(CampWallPlan.GATE_WIDTH - 1, gate.to() - gate.from(), "проём в пять клеток");
        assertTrue(wall.isPost(gate.segment().xAt(gate.from()), gate.segment().zAt(gate.from())),
                "створка стоит на опоре");
        assertTrue(wall.isPost(gate.segment().xAt(gate.to()), gate.segment().zAt(gate.to())),
                "вторая створка тоже");

        int doorIndex = gate.center();
        int doorX = gate.segment().xAt(doorIndex);
        int doorZ = gate.segment().zAt(doorIndex);
        assertFalse(wall.isPost(doorX, doorZ), "в проходе опоры нет");
        assertFalse(wall.isPanel(doorX, doorZ), "в проходе панели нет");
        for (int i = gate.from(); i <= gate.to(); i++) {
            assertFalse(wall.isWire(gate.segment().xAt(i), gate.segment().zAt(i)),
                    "над проёмом проволоки нет");
        }
    }

    @Test
    void short_outline_gets_no_gate() {
        CampShape shape = CampShape.of(List.of(new CampShape.Rect(0, 0, 3, 3)));
        CampWallPlan wall = CampWallPlan.of(shape, new Random(4));

        assertNull(wall.gate(), "на коротком обводе проём не встаёт");
        assertEquals(4, wall.posts().size(), "только угловые опоры");
    }

    @Test
    void same_seed_gives_the_same_wall() {
        CampShape shape = CampShape.of(List.of(new CampShape.Rect(0, 0, 14, 11)));
        CampWallPlan first = CampWallPlan.of(shape, new Random(11));
        CampWallPlan second = CampWallPlan.of(shape, new Random(11));

        assertEquals(first.posts().size(), second.posts().size(), "то же число опор");
        for (int i = 0; i < first.posts().size(); i++) {
            assertEquals(first.posts().get(i)[0], second.posts().get(i)[0], "та же опора по X");
            assertEquals(first.posts().get(i)[1], second.posts().get(i)[1], "та же опора по Z");
        }
    }
}
