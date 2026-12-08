package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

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
        int capped = 0;
        for (int[] wire : wall.wires()) {
            boolean overPost = wall.isPost(wire[0], wire[1]);
            assertTrue(overPost || wall.isPanel(wire[0], wire[1]),
                    "проволока идёт над панелью или накрывает опору");
            assertNotNull(wall.sideOf(wire[0], wire[1]), "у клетки проволоки есть сторона наружу");
            if (overPost) {
                capped++;
            }
        }
        assertTrue(capped > 0, "опоры накрыты проволокой: линия забора непрерывная");
    }

    @Test
    void corner_posts_are_the_segment_ends_only() {
        CampShape shape = CampShape.of(List.of(new CampShape.Rect(0, 0, 13, 9)));
        CampWallPlan wall = CampWallPlan.of(shape, new Random(3));

        List<String> corners = new ArrayList<>();
        for (int[] cell : wall.cornerPosts()) {
            corners.add(cell[0] + "," + cell[1]);
        }
        assertEquals(4, corners.size(), "у прямоугольника четыре угла: " + corners);
        assertTrue(corners.contains("0,0"), "северо-запад");
        assertTrue(corners.contains("12,0"), "северо-восток");
        assertTrue(corners.contains("0,8"), "юго-запад");
        assertTrue(corners.contains("12,8"), "юго-восток");

        CampWallPlan.Gate gate = wall.gate();
        if (gate != null) {
            CampShape.Segment segment = gate.segment();
            String post = segment.xAt(gate.from()) + "," + segment.zAt(gate.from());
            assertFalse(corners.contains(post), "стойка проёма — не угол двора");
        }
        for (int[] cell : wall.cornerPosts()) {
            assertTrue(wall.isPost(cell[0], cell[1]), "угол держит опора");
            assertFalse(wall.isPanel(cell[0], cell[1]), "на опоре нет панели");
        }
    }

    @Test
    void stepped_shape_keeps_a_corner_at_every_turn() {
        // Уголок: северная стена длиннее южной, на востоке ступенька.
        CampShape shape = CampShape.of(List.of(
                new CampShape.Rect(0, 0, 8, 5),
                new CampShape.Rect(0, 0, 4, 9)));
        CampWallPlan wall = CampWallPlan.of(shape, new Random(5));

        List<String> corners = new ArrayList<>();
        for (int[] cell : wall.cornerPosts()) {
            corners.add(cell[0] + "," + cell[1]);
        }
        assertTrue(corners.size() >= 5, "у ступеньки не меньше пяти поворотов: " + corners);
        for (CampShape.Segment segment : shape.segments()) {
            for (int index : new int[] {0, segment.length() - 1}) {
                int x = segment.xAt(index);
                int z = segment.zAt(index);
                // Опора могла уйти под вышку — тогда её в плане нет.
                assertTrue(corners.contains(x + "," + z) || !wall.isPost(x, z),
                        "поворот без угловой опоры: " + x + "," + z);
            }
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
        for (int i = gate.from() + 1; i < gate.to(); i++) {
            assertFalse(wall.isPanel(gate.segment().xAt(i), gate.segment().zAt(i)),
                    "клетка проёма остаётся сетке рамы: " + i);
        }
        for (int i = gate.from(); i <= gate.to(); i++) {
            assertFalse(wall.isWire(gate.segment().xAt(i), gate.segment().zAt(i)),
                    "над проёмом проволоки нет");
        }
    }

    @Test
    void stepped_outline_gets_a_corner_cell_instead_of_a_diagonal_gap() {
        // Южная половина двора шире на клетку: обвод делает ступень, и её
        // отрезки сходятся по диагонали.
        CampShape shape = CampShape.of(List.of(
                new CampShape.Rect(0, 0, 9, 6),
                new CampShape.Rect(0, 6, 10, 6)));
        CampWallPlan wall = CampWallPlan.of(shape, new Random(3));

        assertTrue(wall.isPost(8, 6), "ступень закрыта угловой опорой");
        assertNotNull(wall.sideOf(8, 6), "у угловой опоры есть сторона наружу");
        assertTrue(wall.isWire(8, 6), "проволока идёт и над угловой опорой");

        Set<String> cells = new HashSet<>();
        for (int[] post : wall.posts()) {
            cells.add(post[0] + "," + post[1]);
        }
        for (int[] panel : wall.panels()) {
            cells.add(panel[0] + "," + panel[1]);
        }
        for (String cell : cells) {
            String[] parts = cell.split(",");
            int x = Integer.parseInt(parts[0]);
            int z = Integer.parseInt(parts[1]);
            for (int dx = -1; dx <= 1; dx += 2) {
                for (int dz = -1; dz <= 1; dz += 2) {
                    if (!cells.contains((x + dx) + "," + (z + dz))) {
                        continue;
                    }
                    assertTrue(cells.contains((x + dx) + "," + z)
                                    || cells.contains(x + "," + (z + dz)),
                            "линия стены без диагонального стыка у " + cell);
                }
            }
        }
    }

    @Test
    void gate_can_be_pinned_to_a_cell_of_the_outline() {
        int last = 20;
        CampShape shape = CampShape.of(List.of(new CampShape.Rect(0, 0, last + 1, last + 1)));
        CampWallPlan wall = CampWallPlan.of(shape, new Random(7), 10, last);

        CampWallPlan.Gate gate = wall.gate();
        assertNotNull(gate, "на южной стене ворота есть");
        assertEquals(CampShape.Side.SOUTH, gate.segment().side(), "ворота на южной стене");
        assertEquals(CampWallPlan.GATE_WIDTH - 1, gate.to() - gate.from(), "проём в пять клеток");
        assertEquals(10, gate.segment().xAt(gate.center()), "створка на заданной клетке");
        assertEquals(last, gate.segment().zAt(gate.center()), "и на той же стене");
        assertEquals(8, gate.from(), "рама начинается в восьми клетках от запада");
        assertEquals(12, gate.to(), "и кончается в двенадцати");
    }

    @Test
    void tower_takes_its_cells_out_of_the_wall() {
        int last = 20;
        CampShape shape = CampShape.of(List.of(new CampShape.Rect(0, 0, last + 1, last + 1)));
        CampWatchtowerLayout tower = CampWatchtowerLayout.choose(shape, java.util.Set.of(), 5L);
        CampWallPlan wall = CampWallPlan.of(shape, new Random(9), 10, last, tower);

        int hidden = 0;
        for (int offset = -2; offset <= 2; offset++) {
            hidden++;
            int x = tower.wallX(offset);
            int z = tower.wallZ(offset);
            assertFalse(wall.isPost(x, z), "в клетках вышки опоры нет");
            assertFalse(wall.isPanel(x, z), "и панели нет: забор ставит вышка");
        }
        assertEquals(CampWatchtowerLayout.FOOTPRINT, hidden, "вышка занимает пять клеток стены");
        assertNotNull(wall.gate(), "ворота остаются на своём месте");
        assertFalse(wall.gate().segment().equals(tower.segment())
                        && wall.gate().from() <= tower.from() + 4
                        && wall.gate().to() >= tower.from(),
                "проём не может стоять в пяти клетках вышки");
    }

    @Test
    void tower_body_stays_inside_the_courtyard() {
        CampShape shape = CampShape.of(List.of(new CampShape.Rect(0, 0, 21, 21)));
        for (long seed = 0; seed < 20; seed++) {
            CampWatchtowerLayout tower = CampWatchtowerLayout.choose(shape, java.util.Set.of(), seed);
            int cells = 0;
            for (int lx = 0; lx <= 20; lx++) {
                for (int lz = 0; lz <= 20; lz++) {
                    if (tower.covers(lx, lz)) {
                        cells++;
                        assertTrue(shape.contains(lx, lz),
                                "тело вышки за двором: " + lx + "," + lz);
                    }
                }
            }
            assertEquals(CampWatchtowerLayout.FOOTPRINT * CampWatchtowerLayout.FOOTPRINT, cells,
                    "вышка занимает ровно свой квадрат");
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

    @Test
    void watchtower_leaves_no_loose_panels_on_the_fence() {
        for (long seed = 0; seed < 48; seed++) {
            CampWallPlan wall = campWall(seed);
            for (int[] panel : wall.panels()) {
                int x = panel[0];
                int z = panel[1];
                CampShape.Side side = wall.sideOf(x, z);
                assertNotNull(side, "у панели есть сторона: " + x + "," + z);
                int dx = side.dx() == 0 ? 1 : 0;
                int dz = dx == 1 ? 0 : 1;
                boolean before = wall.isPost(x - dx, z - dz) || wall.isPanel(x - dx, z - dz);
                boolean after = wall.isPost(x + dx, z + dz) || wall.isPanel(x + dx, z + dz);
                assertTrue(before || after, "панель повисла без опоры: сид " + seed
                        + ", клетка " + x + "," + z + " поперёк " + side);
            }
        }
    }

    /** Двор с вышкой так, как его собирает планировщик площадки. */
    private static CampWallPlan campWall(long seed) {
        int gap = CampModuleGrid.FENCE_GAP;
        CampModuleGrid.Layout layout = CampModuleGrid.compose(seed);
        int radius = layout.requiredRadius(12);
        int side = radius * 2;
        List<CampModuleGrid.ModuleCell> placed = layout.cells(side + 1, gap);
        CampShape.Rect plaza = CampModuleGrid.tentPlaza(placed, layout.westSide(), gap);
        CampShape.Side towerSide = layout.westSide() ? CampShape.Side.EAST : CampShape.Side.WEST;
        CampShape shape = CampModuleGrid.courtyard(placed, radius, gap, towerSide, plaza);
        // Ворота — на самом длинном южном отрезке: у двора бывает выступ
        // южнее основной стены, и строка maxZ дала бы торец этого выступа.
        CampShape.Segment gateWall = null;
        for (CampShape.Segment segment : shape.segments()) {
            if (segment.side() != CampShape.Side.SOUTH
                    || segment.length() < CampWallPlan.GATE_WIDTH) {
                continue;
            }
            if (gateWall == null || segment.length() > gateWall.length()) {
                gateWall = segment;
            }
        }
        int gateZ = gateWall == null ? shape.maxZ() : gateWall.fixed();
        int gateX = radius;
        int bestDistance = Integer.MAX_VALUE;
        if (gateWall != null) {
            for (int i = 0; i < gateWall.length(); i++) {
                if (Math.abs(gateWall.xAt(i) - radius) < bestDistance) {
                    bestDistance = Math.abs(gateWall.xAt(i) - radius);
                    gateX = gateWall.xAt(i);
                }
            }
        }
        Set<Long> blocked = new HashSet<>();
        for (CampModuleGrid.ModuleCell cell : placed) {
            for (int dx = 0; dx < CampModuleGrid.MODULE_WIDTH; dx++) {
                for (int dz = 0; dz < CampModuleGrid.MODULE_WIDTH; dz++) {
                    blocked.add(CampWatchtowerLayout.cellKey(cell.x() + dx, cell.z() + dz));
                }
            }
        }
        for (int dx = -CampModuleGrid.CAMPFIRE_HALF; dx <= CampModuleGrid.CAMPFIRE_HALF; dx++) {
            for (int dz = -CampModuleGrid.CAMPFIRE_HALF; dz <= CampModuleGrid.CAMPFIRE_HALF; dz++) {
                blocked.add(CampWatchtowerLayout.cellKey(radius + dx, radius + dz));
            }
        }
        for (int x = gateX - 3; x <= gateX + 3; x++) {
            blocked.add(CampWatchtowerLayout.cellKey(x, gateZ));
        }
        CampWatchtowerLayout tower = CampWatchtowerLayout.choose(shape, blocked, seed, towerSide);
        return CampWallPlan.of(shape, new Random(seed), gateX, gateZ, tower);
    }
}
