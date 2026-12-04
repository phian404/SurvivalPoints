package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
