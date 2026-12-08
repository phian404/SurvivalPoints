package com.phian404.survivalpoints.camp.layout;

import com.phian404.survivalpoints.camp.CampTents;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Раскладка модулей: сетка, стык через общую опору и состав по сиду.
 *
 * <p>Числа берутся из констант раскладки, поэтому тест не разойдётся с кодом,
 * если ширина модуля или отступ до забора поменяются.
 */
class CampModuleGridTest {

    private static final long SEED = 4242L;

    @Test
    void neighbouring_modules_stand_exactly_one_pitch_apart() {
        CampModuleGrid.Layout layout = CampModuleGrid.compose(SEED);
        boolean found = false;
        for (CampModuleGrid.Module a : layout.modules()) {
            for (CampModuleGrid.Module b : layout.modules()) {
                if (a == b || !a.sharesPostWith(b)) {
                    continue;
                }
                found = true;
                int dx = Math.abs(a.originX(layout.pitch()) - b.originX(layout.pitch()));
                int dz = Math.abs(a.originZ(layout.pitch()) - b.originZ(layout.pitch()));
                assertEquals(layout.pitch(), dx + dz,
                        "соседние модули должны стоять ровно в шаг сетки");
            }
        }
        assertTrue(found, "в лагере должен быть хотя бы один стык модулей");
    }

    @Test
    void module_width_is_four_cells_plus_the_corner_post() {
        assertEquals(CampModuleGrid.MODULE_WIDTH, CampModuleGrid.PITCH + 1,
                "модуль шириной 4k+1 делит с соседом ровно одну опору");
    }

    @Test
    void free_cell_between_modules_widens_the_pitch_by_two() {
        List<CampModuleGrid.Module> pair = List.of(
                new CampModuleGrid.Module(CampModuleGrid.Kind.WORKSHOP, 0, 0),
                new CampModuleGrid.Module(CampModuleGrid.Kind.STORAGE, 0, 1));
        CampModuleGrid.Layout shared = new CampModuleGrid.Layout(pair, true, 0);
        CampModuleGrid.Layout apart = new CampModuleGrid.Layout(pair, true, 1);
        assertEquals(CampModuleGrid.PITCH, shared.pitch());
        assertEquals(CampModuleGrid.PITCH + 2, apart.pitch(),
                "проход в одну клетку отодвигает модуль на две: одна клетка вместо "
                        + "общей опоры, вторая — сам проход");
        int corner = pair.get(0).originZ(apart.pitch()) + CampModuleGrid.MODULE_WIDTH;
        int free = pair.get(1).originZ(apart.pitch()) - corner;
        assertEquals(1, free, "между соседями должен освободиться ровно один проход");
        assertEquals(shared.depth() + 2, apart.depth(),
                "вместе с шагом растёт габарит построек");
        assertEquals(apart.pitch(), Math.abs(
                        pair.get(1).originZ(apart.pitch()) - pair.get(0).originZ(apart.pitch())),
                "углы модулей расходятся ровно на шаг сетки");
    }

    @Test
    void gap_is_chosen_by_seed() {
        boolean shared = false;
        boolean apart = false;
        for (long seed = 0; seed < 64; seed++) {
            int gap = CampModuleGrid.compose(seed).gap();
            shared |= gap == 0;
            apart |= gap == 1;
        }
        assertTrue(shared && apart, "по сиду должны встречаться оба зазора: 0 и 1");
    }

    @Test
    void composition_is_connected_and_deterministic() {
        for (long seed = 0; seed < 200; seed++) {
            CampModuleGrid.Layout layout = CampModuleGrid.compose(seed);
            assertEquals(CampModuleGrid.compose(seed), layout,
                    "тот же сид должен давать тот же лагерь");
            assertTrue(layout.isConnected(), "модули сида " + seed + " не связаны в одно строение");
            assertNotNull(layout.ofKind(CampModuleGrid.Kind.STORAGE),
                    "склад обязателен в каждом лагере");
            assertTrue(layout.modules().size() >= 2 && layout.modules().size() <= 6,
                    "состав сида " + seed + " вышел за разумный предел");
        }
    }

    @Test
    void side_covers_the_buildings_with_a_walkway() {
        for (long seed = 0; seed < 200; seed++) {
            CampModuleGrid.Layout layout = CampModuleGrid.compose(seed);
            int side = layout.requiredSide();
            assertEquals(0, side & 1, "сторона двора всегда чётная");
            assertTrue(side >= Math.max(layout.width(), layout.depth())
                            + CampModuleGrid.FENCE_GAP * 2,
                    "забор должен отступать от построек на " + CampModuleGrid.FENCE_GAP + " клетку");
        }
    }

    @Test
    void modules_sit_inside_the_courtyard_with_a_walkway_to_the_fence() {
        for (long seed = 0; seed < 200; seed++) {
            CampModuleGrid.Layout layout = CampModuleGrid.compose(seed);
            int cells = layout.requiredRadius(0) * 2 + 1;
            int width = layout.width();
            int depth = layout.depth();
            List<CampModuleGrid.ModuleCell> placed = layout.cells(cells);
            assertEquals(layout.modules().size(), placed.size(),
                    "каждый модуль сида " + seed + " должен получить клетку");
            for (CampModuleGrid.ModuleCell cell : placed) {
                assertTrue(cell.x() >= CampModuleGrid.FENCE_GAP, "модуль сида " + seed
                        + " прижат к западному забору");
                assertTrue(cell.z() >= CampModuleGrid.FENCE_GAP, "модуль сида " + seed
                        + " прижат к северному забору");
                assertTrue(cell.x() + CampModuleGrid.MODULE_WIDTH
                                <= cells - CampModuleGrid.FENCE_GAP,
                        "модуль сида " + seed + " вышел за восточный забор");
                assertTrue(cell.z() + CampModuleGrid.MODULE_WIDTH
                                <= cells - CampModuleGrid.FENCE_GAP,
                        "модуль сида " + seed + " вышел за южный забор");
                assertTrue(cell.centerX() >= 0 && cell.centerX() < cells,
                        "центр модуля сида " + seed + " вне двора");
            }
            int nearX = placed.stream().mapToInt(CampModuleGrid.ModuleCell::x).min().orElse(0);
            int farX = placed.stream().mapToInt(CampModuleGrid.ModuleCell::x).max().orElse(0)
                    + CampModuleGrid.MODULE_WIDTH;
            int nearZ = placed.stream().mapToInt(CampModuleGrid.ModuleCell::z).min().orElse(0);
            assertEquals(CampModuleGrid.FENCE_GAP, nearZ,
                    "застройка сида " + seed + " должна стоять у северного края двора");
            if (layout.westSide()) {
                assertEquals(CampModuleGrid.FENCE_GAP, nearX,
                        "застройка сида " + seed + " должна быть прижата к западу");
                assertTrue(cells - farX > CampModuleGrid.FENCE_GAP,
                        "перед застройкой сида " + seed + " должен остаться свободный плац");
            } else {
                assertEquals(cells - CampModuleGrid.FENCE_GAP, farX,
                        "застройка сида " + seed + " должна быть прижата к востоку");
                assertTrue(nearX > CampModuleGrid.FENCE_GAP,
                        "перед застройкой сида " + seed + " должен остаться свободный плац");
            }
            assertEquals(width, placed.stream().mapToInt(CampModuleGrid.ModuleCell::x).max()
                            .orElse(0) - nearX + CampModuleGrid.MODULE_WIDTH,
                    "ширина колонки модулей сида " + seed + " не совпала с раскладкой");
            assertEquals(depth, placed.stream().mapToInt(CampModuleGrid.ModuleCell::z).max()
                            .orElse(0)
                            - placed.stream().mapToInt(CampModuleGrid.ModuleCell::z).min()
                            .orElse(0) + CampModuleGrid.MODULE_WIDTH,
                    "глубина модулей сида " + seed + " не совпала с раскладкой");
        }
    }

    @Test
    void courtyard_too_small_for_the_layout_is_rejected() {
        CampModuleGrid.Layout layout = CampModuleGrid.compose(SEED);
        int cells = layout.requiredSide() - 1;
        assertThrows(IllegalArgumentException.class, () -> layout.cells(cells),
                "двор уже построек должен отвергаться, а не обрезать модули");
    }

    @Test
    void farm_storage_pair_stands_together_at_the_edge() {        Set<Boolean> sides = new HashSet<>();
        for (long seed = 0; seed < 200; seed++) {
            CampModuleGrid.Layout layout = CampModuleGrid.compose(seed);
            CampModuleGrid.Module farm = layout.ofKind(CampModuleGrid.Kind.FARM);
            CampModuleGrid.Module storage = layout.ofKind(CampModuleGrid.Kind.STORAGE);
            assertNotNull(farm, "ферма обязательна в каждом лагере: сид " + seed);
            assertEquals(storage.gridZ(), farm.gridZ(),
                    "склад и ферма сида " + seed + " должны стоять в одном ряду");
            assertEquals(1, Math.abs(storage.gridX() - farm.gridX()),
                    "склад и ферма сида " + seed + " должны стоять вплотную");
            int minX = layout.modules().stream()
                    .filter(m -> m.kind() != CampModuleGrid.Kind.FARM
                            && m.kind() != CampModuleGrid.Kind.STORAGE)
                    .mapToInt(CampModuleGrid.Module::gridX).min().orElse(0);
            int maxX = layout.modules().stream()
                    .filter(m -> m.kind() != CampModuleGrid.Kind.FARM
                            && m.kind() != CampModuleGrid.Kind.STORAGE)
                    .mapToInt(CampModuleGrid.Module::gridX).max().orElse(0);
            int pairMin = Math.min(farm.gridX(), storage.gridX());
            int pairMax = Math.max(farm.gridX(), storage.gridX());
            if (layout.westSide()) {
                assertEquals(minX - 2, pairMin,
                        "пара сида " + seed + " должна стоять с краю, сбоку от комнат");
            } else {
                assertEquals(maxX + 2, pairMax,
                        "пара сида " + seed + " должна стоять с краю, сбоку от комнат");
            }
            sides.add(layout.westSide());
        }
        assertEquals(Set.of(true, false), sides, "пара должна вставать по обе стороны лагеря");
    }

    @Test
    void courtyard_follows_the_buildings_instead_of_the_square() {
        for (long seed = 0; seed < 200; seed++) {
            CampModuleGrid.Layout layout = CampModuleGrid.compose(seed);
            for (int gap = 1; gap <= CampModuleGrid.FENCE_GAP + 1; gap++) {
                int radius = layout.requiredRadius(0, gap);
                int side = radius * 2;
                List<CampModuleGrid.ModuleCell> placed = layout.cells(side, gap);
                CampShape shape = CampModuleGrid.courtyard(placed, radius, gap);
                int square = (side + 1) * (side + 1);
                int width = shape.maxX() - shape.minX() + 1;
                int depth = shape.maxZ() - shape.minZ() + 1;
                assertTrue(shape.cellCount() < square,
                        "двор сида " + seed + " при зазоре " + gap + " не компактнее квадрата");
                assertTrue(width != depth, "двор сида " + seed + " при зазоре " + gap
                        + " вышел квадратным " + width + "x" + depth);
                assertTrue(depth < side + 1, "двор сида " + seed + " при зазоре " + gap
                        + " не короче квадрата по глубине");
                for (CampModuleGrid.ModuleCell cell : placed) {
                    assertTrue(shape.contains(cell.x(), cell.z()),
                            "северо-западный угол модуля сида " + seed + " вне двора");
                    assertTrue(shape.contains(cell.x() + CampModuleGrid.MODULE_WIDTH - 1,
                                    cell.z() + CampModuleGrid.MODULE_WIDTH - 1),
                            "юго-восточный угол модуля сида " + seed + " вне двора");
                }
                assertTrue(shape.contains(radius, radius), "костёр сида " + seed + " вне двора");
            }
        }
    }

    @Test
    void courtyard_is_connected_from_the_buildings_to_the_campfire() {
        for (long seed = 0; seed < 200; seed++) {
            CampModuleGrid.Layout layout = CampModuleGrid.compose(seed);
            int radius = layout.requiredRadius(0);
            int side = radius * 2;
            List<CampModuleGrid.ModuleCell> placed = layout.cells(side);
            CampShape shape = CampModuleGrid.courtyard(placed, radius, CampModuleGrid.FENCE_GAP);
            assertEquals(shape.cellCount(), reached(shape, placed.get(0)),
                    "двор сида " + seed + " распался на несвязанные пятна");
        }
    }

    @Test
    void courtyard_keeps_a_walkway_between_the_buildings_and_the_fence() {
        for (long seed = 0; seed < 200; seed++) {
            CampModuleGrid.Layout layout = CampModuleGrid.compose(seed);
            int gap = CampModuleGrid.FENCE_GAP;
            int radius = layout.requiredRadius(0);
            List<CampModuleGrid.ModuleCell> placed = layout.cells(radius * 2);
            CampShape shape = CampModuleGrid.courtyard(placed, radius, gap);
            for (CampModuleGrid.ModuleCell cell : placed) {
                assertTrue(shape.contains(cell.x(), cell.z() - gap),
                        "у модуля сида " + seed + " нет прохода с севера");
                assertFalse(shape.contains(cell.x(), cell.z() - gap - 1),
                        "проход сида " + seed + " шире зазора до забора");
            }
        }
    }

    @Test
    void courtyard_without_modules_is_rejected() {
        assertThrows(IllegalArgumentException.class,
                () -> CampModuleGrid.courtyard(List.of(), 8, 1),
                "двор без модулей строить не из чего");
    }

    /** Сколько клеток формы связано с клеткой {@code start} по сторонам. */
    private static int reached(CampShape shape, CampModuleGrid.ModuleCell start) {
        Set<Long> seen = new HashSet<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        queue.add(new int[]{start.x(), start.z()});
        seen.add(key(start.x(), start.z()));
        int[] dx = {1, -1, 0, 0};
        int[] dz = {0, 0, 1, -1};
        while (!queue.isEmpty()) {
            int[] cell = queue.remove();
            for (int i = 0; i < 4; i++) {
                int x = cell[0] + dx[i];
                int z = cell[1] + dz[i];
                if (shape.contains(x, z) && seen.add(key(x, z))) {
                    queue.add(new int[]{x, z});
                }
            }
        }
        return seen.size();
    }

    @Test
    void tent_alley_has_five_disjoint_tents_inside_the_block() {
        int x0 = 4;
        int z0 = 7;
        List<int[]> tents = CampTentBlock.tents(x0, z0);
        assertEquals(CampTents.TENT_COUNT, tents.size(), "в проулке пять палаток");
        assertTrue(footprintsDisjoint(tents), "палатки проулка не перекрываются");
        int half = CampTentBlock.TENT_SPAN / 2;
        for (int[] tent : tents) {
            assertTrue(tent[0] - half >= x0, "палатка не выходит западнее блока: " + tent[0]);
            assertTrue(tent[0] + half < x0 + CampTentBlock.WIDTH,
                    "палатка не выходит восточнее блока: " + tent[0]);
            assertTrue(tent[1] - half >= z0, "палатка не выходит севернее блока: " + tent[1]);
            assertTrue(tent[1] + half < z0 + CampTentBlock.HEIGHT,
                    "палатка не выходит южнее блока: " + tent[1]);
        }
    }

    @Test
    void tent_alley_is_three_tents_west_and_two_east_of_the_trunk() {
        int trunk = CampTentBlock.trunkX(0);
        List<int[]> tents = CampTentBlock.tents(0, 0);
        long west = tents.stream().filter(tent -> tent[0] < trunk).count();
        long east = tents.stream().filter(tent -> tent[0] > trunk).count();
        assertEquals(3, west, "три палатки западнее ствола");
        assertEquals(2, east, "две палатки восточнее ствола");
    }

    @Test
    void tent_alley_path_reaches_every_tent() {
        int x0 = 2;
        int z0 = 3;
        Set<Long> path = new HashSet<>();
        for (int[] cell : CampTentBlock.paths(x0, z0)) {
            path.add(key(cell[0], cell[1]));
        }
        assertEquals(CampTentBlock.HEIGHT + 5, path.size(), "ствол и пять веток без повторов");
        for (int z = z0; z < z0 + CampTentBlock.HEIGHT; z++) {
            assertTrue(path.contains(key(CampTentBlock.trunkX(x0), z)),
                    "ствол идёт по всей высоте блока, z=" + z);
        }
        int half = CampTentBlock.TENT_SPAN / 2;
        for (int[] tent : CampTentBlock.tents(x0, z0)) {
            boolean reaches = false;
            for (int dx = -half; dx <= half && !reaches; dx++) {
                for (int dz = -half; dz <= half && !reaches; dz++) {
                    int x = tent[0] + dx;
                    int z = tent[1] + dz;
                    reaches = path.contains(key(x + 1, z)) || path.contains(key(x - 1, z))
                            || path.contains(key(x, z + 1)) || path.contains(key(x, z - 1));
                }
            }
            assertTrue(reaches, "к палатке " + tent[0] + "," + tent[1] + " идёт ветка");
        }
    }

    @Test
    void tent_alley_keeps_barrel_off_the_tents() {
        int x0 = 1;
        int z0 = 1;
        int[] barrel = CampTentBlock.barrel(x0, z0);
        Set<Long> tents = new HashSet<>();
        int half = CampTentBlock.TENT_SPAN / 2;
        for (int[] tent : CampTentBlock.tents(x0, z0)) {
            for (int dx = -half; dx <= half; dx++) {
                for (int dz = -half; dz <= half; dz++) {
                    tents.add(key(tent[0] + dx, tent[1] + dz));
                }
            }
        }
        assertFalse(tents.contains(key(barrel[0], barrel[1])), "бочка не стоит на палатке");
        assertTrue(barrel[0] >= x0 && barrel[0] < x0 + CampTentBlock.WIDTH,
                "бочка внутри блока по X");
        assertTrue(barrel[1] >= z0 && barrel[1] < z0 + CampTentBlock.HEIGHT,
                "бочка внутри блока по Z");
    }

    @Test
    void courtyard_with_the_tent_plaza_is_one_whole_without_hollows() {
        for (long seed = 0; seed < 200; seed++) {
            CampModuleGrid.Layout layout = CampModuleGrid.compose(seed);
            for (int gap = 1; gap <= 2; gap++) {
                for (int radius = 12; radius <= 13; radius++) {
                    if (layout.requiredRadius(radius, gap) != radius) {
                        continue;
                    }
                    List<CampModuleGrid.ModuleCell> placed = layout.cells(radius * 2 + 1, gap);
                    CampShape.Rect plaza = CampModuleGrid.tentPlaza(placed, layout.westSide(), gap);
                    CampShape.Side towerSide = layout.westSide()
                            ? CampShape.Side.EAST
                            : CampShape.Side.WEST;
                    CampShape shape = CampModuleGrid.courtyard(placed, radius, gap, towerSide, plaza);
                    String where = "сид " + seed + ", зазор " + gap + ", радиус " + radius;
                    assertEquals(shape.cellCount(), reached(shape, placed.get(0)),
                            "двор " + where + " распался на несвязанные пятна");
                    assertEquals(0, hollows(shape), "во дворе " + where + " осталась пустота");
                    for (int dx = 0; dx < CampTentBlock.WIDTH; dx++) {
                        for (int dz = 0; dz < CampTentBlock.HEIGHT; dz++) {
                            assertTrue(shape.contains(plaza.x() + dx, plaza.z() + dz),
                                    "плац палаток " + where + " вышел за двор");
                        }
                    }
                }
            }
        }
    }

    @Test
    void required_radius_leaves_room_for_the_tent_plaza_next_to_the_campfire() {
        for (long seed = 0; seed < 50; seed++) {
            CampModuleGrid.Layout layout = CampModuleGrid.compose(seed);
            for (int gap = 1; gap <= 2; gap++) {
                int radius = layout.requiredRadius(0, gap);
                List<CampModuleGrid.ModuleCell> placed = layout.cells(radius * 2 + 1, gap);
                CampShape.Rect plaza = CampModuleGrid.tentPlaza(placed, layout.westSide(), gap);
                int fireMinX = radius - CampModuleGrid.CAMPFIRE_HALF;
                int fireMaxX = radius + CampModuleGrid.CAMPFIRE_HALF;
                assertTrue(plaza.x() + CampTentBlock.WIDTH - 1 < fireMinX
                                || plaza.x() > fireMaxX,
                        "плац сида " + seed + " при зазоре " + gap + " ложится на резерв костра");
            }
        }
    }

    @Test
    void heart_path_to_the_tent_alley_keeps_off_the_fence_line() {
        int gap = CampModuleGrid.FENCE_GAP;
        for (long seed = 0; seed < 50; seed++) {
            CampModuleGrid.Layout layout = CampModuleGrid.compose(seed);
            int radius = layout.requiredRadius(0, gap);
            List<CampModuleGrid.ModuleCell> placed = layout.cells(radius * 2 + 1, gap);
            CampShape.Rect plaza = CampModuleGrid.tentPlaza(placed, layout.westSide(), gap);
            CampShape.Side towerSide = layout.westSide()
                    ? CampShape.Side.EAST
                    : CampShape.Side.WEST;
            CampShape shape = CampModuleGrid.courtyard(placed, radius, gap, towerSide, plaza);
            String where = "сид " + seed;
            List<CampPathLayout.Cell> branch = CampPathLayout.heartToTents(radius,
                    radius + CampModuleGrid.CAMPFIRE_HALF, plaza.x(), plaza.z());
            Set<Long> alley = new HashSet<>();
            for (int[] cell : CampTentBlock.paths(plaza.x(), plaza.z())) {
                alley.add(key(cell[0], cell[1]));
            }
            for (CampPathLayout.Cell cell : branch) {
                assertTrue(shape.contains(cell.x(), cell.z()),
                        "ветка к палаткам " + where + " вышла за двор: "
                                + cell.x() + "," + cell.z());
                assertTrue(insideWithNeighbours(shape, cell.x(), cell.z()),
                        "ветка к палаткам " + where + " идёт по линии забора: "
                                + cell.x() + "," + cell.z());
            }
            CampPathLayout.Cell last = branch.get(branch.size() - 1);
            boolean joined = alley.contains(key(last.x(), last.z()));
            for (int i = 0; !joined && i < 4; i++) {
                joined = alley.contains(key(last.x() + NEIGHBOUR_X[i], last.z() + NEIGHBOUR_Z[i]));
            }
            assertTrue(joined, "ветка к палаткам " + where + " не дошла до ствола проулка");
        }
    }

    private static final int[] NEIGHBOUR_X = {1, -1, 0, 0};
    private static final int[] NEIGHBOUR_Z = {0, 0, 1, -1};

    /** Клетка и все её соседи внутри двора: забор сюда не встанет. */
    private static boolean insideWithNeighbours(CampShape shape, int x, int z) {
        for (int i = 0; i < 4; i++) {
            if (!shape.contains(x + NEIGHBOUR_X[i], z + NEIGHBOUR_Z[i])) {
                return false;
            }
        }
        return true;
    }

    /** Пустые клетки внутри обвода, до которых нельзя дойти снаружи. */
    private static int hollows(CampShape shape) {
        Set<Long> outside = new HashSet<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        queue.add(new int[]{shape.minX() - 1, shape.minZ() - 1});
        outside.add(key(shape.minX() - 1, shape.minZ() - 1));
        int[] dx = {1, -1, 0, 0};
        int[] dz = {0, 0, 1, -1};
        while (!queue.isEmpty()) {
            int[] cell = queue.remove();
            for (int i = 0; i < 4; i++) {
                int x = cell[0] + dx[i];
                int z = cell[1] + dz[i];
                if (x < shape.minX() - 1 || z < shape.minZ() - 1
                        || x > shape.maxX() + 1 || z > shape.maxZ() + 1) {
                    continue;
                }
                if (shape.contains(x, z) || !outside.add(key(x, z))) {
                    continue;
                }
                queue.add(new int[]{x, z});
            }
        }
        int hollows = 0;
        for (int x = shape.minX(); x <= shape.maxX(); x++) {
            for (int z = shape.minZ(); z <= shape.maxZ(); z++) {
                if (!shape.contains(x, z) && !outside.contains(key(x, z))) {
                    hollows++;
                }
            }
        }
        return hollows;
    }

    private static boolean footprintsDisjoint(List<int[]> layout) {
        Set<Long> used = new HashSet<>();
        int half = CampTentBlock.TENT_SPAN / 2;
        for (int[] tent : layout) {
            for (int dx = -half; dx <= half; dx++) {
                for (int dz = -half; dz <= half; dz++) {
                    if (!used.add(key(tent[0] + dx, tent[1] + dz))) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }
}
