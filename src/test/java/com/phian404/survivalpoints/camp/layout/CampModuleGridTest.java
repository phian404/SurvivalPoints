package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
                int dx = Math.abs(a.originX() - b.originX());
                int dz = Math.abs(a.originZ() - b.originZ());
                assertEquals(CampModuleGrid.PITCH, dx + dz,
                        "соседние модули должны делить одну опору, а не стоять врозь");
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
    void farm_storage_pair_stands_together_at_the_edge() {
        Set<Boolean> sides = new HashSet<>();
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
    void storage_mirrors_both_ways() {
        Set<Boolean> seen = new HashSet<>();
        for (long seed = 0; seed < 200; seed++) {
            CampModuleGrid.Module storage = CampModuleGrid.compose(seed)
                    .ofKind(CampModuleGrid.Kind.STORAGE);
            seen.add(storage.mirrored());
        }
        assertEquals(Set.of(true, false), seen, "склад должен встречаться в обоих вариантах");
    }
}
