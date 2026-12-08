package com.phian404.survivalpoints.camp.layout;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Стык вышки с забором и площадка под дерево.
 *
 * <p>Проверки идут по тем же сидам, что и настоящая генерация: двор собирается
 * раскладкой модулей, карман режется по готовой форме, вышка ставится в карман,
 * а стена раскладывается по обводу. Раньше на этих же сидах в теле вышки
 * оказывались чужие опоры, а рядом с её ногами — вторые столбы.
 */
class CampPocketTest {

    /** Сколько лагерей проверяется в каждом тесте. */
    private static final int SEEDS = 200;

    /** Запрошенный радиус: планировщик поднимает его до нужного сам. */
    private static final int REQUESTED_RADIUS = 12;

    @Test
    void pocket_is_exactly_the_tower_square() {
        for (long seed = 0; seed < SEEDS; seed++) {
            Scene scene = scene(seed);
            assertNotNull(scene.tower(), "карман под вышку есть: сид " + seed);
            CampShape.Rect pocket = CampModuleGrid.pocketRect(scene.base(), scene.towerSide());
            CampWatchtowerLayout tower = scene.tower();
            int half = CampWatchtowerLayout.FOOTPRINT / 2;
            assertEquals(pocket.x(), tower.centerX() - half, "карман по X: сид " + seed);
            assertEquals(pocket.z(), tower.centerZ() - half, "карман по Z: сид " + seed);
            assertEquals(CampWatchtowerLayout.FOOTPRINT, pocket.width(), "карман в пять клеток");
            assertEquals(CampWatchtowerLayout.FOOTPRINT, pocket.depth(), "карман в пять клеток");
            for (int dx = 0; dx < pocket.width(); dx++) {
                for (int dz = 0; dz < pocket.depth(); dz++) {
                    assertTrue(scene.shape().contains(pocket.x() + dx, pocket.z() + dz),
                            "клетка кармана во дворе: сид " + seed);
                }
            }
        }
    }

    @Test
    void tower_body_holds_no_wall_cells() {
        for (long seed = 0; seed < SEEDS; seed++) {
            Scene scene = scene(seed);
            CampWatchtowerLayout tower = scene.tower();
            for (int dz = -2; dz <= 2; dz++) {
                for (int dx = -2; dx <= 2; dx++) {
                    int x = tower.centerX() + dx;
                    int z = tower.centerZ() + dz;
                    assertFalse(scene.wall().isPost(x, z),
                            "опора в теле вышки: сид " + seed + ", клетка " + x + "," + z);
                    assertFalse(scene.wall().isPanel(x, z),
                            "панель в теле вышки: сид " + seed + ", клетка " + x + "," + z);
                }
            }
        }
    }

    @Test
    void fence_has_no_two_posts_in_a_row() {
        for (long seed = 0; seed < SEEDS; seed++) {
            Scene scene = scene(seed);
            Set<Long> posts = new HashSet<>();
            for (int[] post : scene.wall().posts()) {
                posts.add(CampShape.key(post[0], post[1]));
            }
            for (int[] post : scene.wall().posts()) {
                assertFalse(posts.contains(CampShape.key(post[0] + 1, post[1])),
                        "две опоры подряд по X: сид " + seed + ", клетка " + post[0] + "," + post[1]);
                assertFalse(posts.contains(CampShape.key(post[0], post[1] + 1)),
                        "две опоры подряд по Z: сид " + seed + ", клетка " + post[0] + "," + post[1]);
            }
        }
    }

    @Test
    void tree_plot_is_free_and_inside_the_courtyard() {
        for (long seed = 0; seed < SEEDS; seed++) {
            Scene scene = scene(seed);
            CampShape.Rect plot = scene.plot();
            CampWatchtowerLayout tower = scene.tower();
            int fireMin = scene.radius() - CampModuleGrid.CAMPFIRE_HALF;
            int fireMax = scene.radius() + CampModuleGrid.CAMPFIRE_HALF;
            for (int dx = 0; dx < plot.width(); dx++) {
                for (int dz = 0; dz < plot.depth(); dz++) {
                    int x = plot.x() + dx;
                    int z = plot.z() + dz;
                    assertTrue(scene.shape().contains(x, z),
                            "площадка под дерево во дворе: сид " + seed + ", клетка " + x + "," + z);
                    assertFalse(tower.covers(x, z),
                            "дерево не на вышке: сид " + seed + ", клетка " + x + "," + z);
                    assertFalse(x >= fireMin && x <= fireMax && z >= fireMin && z <= fireMax,
                            "дерево не на костре: сид " + seed + ", клетка " + x + "," + z);
                    assertFalse(insideModule(scene, x, z),
                            "дерево не в модуле: сид " + seed + ", клетка " + x + "," + z);
                }
            }
            CampShape.Rect plaza = scene.plaza();
            boolean overlapsPlaza = plot.x() < plaza.x() + plaza.width()
                    && plot.x() + plot.width() > plaza.x()
                    && plot.z() < plaza.z() + plaza.depth()
                    && plot.z() + plot.depth() > plaza.z();
            assertFalse(overlapsPlaza, "дерево не на проулке палаток: сид " + seed);
        }
    }

    private static boolean insideModule(Scene scene, int x, int z) {
        for (CampModuleGrid.ModuleCell cell : scene.placed()) {
            if (x >= cell.x() && x < cell.x() + CampModuleGrid.MODULE_WIDTH
                    && z >= cell.z() && z < cell.z() + CampModuleGrid.MODULE_WIDTH) {
                return true;
            }
        }
        return false;
    }

    /**
     * Двор так, как его собирает планировщик площадки: раскладка, плац, форма,
     * вышка в кармане и стена по обводу.
     */
    private static Scene scene(long seed) {
        int gap = CampModuleGrid.FENCE_GAP;
        CampModuleGrid.Layout layout = CampModuleGrid.compose(seed);
        int radius = layout.requiredRadius(REQUESTED_RADIUS);
        List<CampModuleGrid.ModuleCell> placed = layout.cells(radius * 2 + 1, gap);
        CampShape.Rect plaza = CampModuleGrid.tentPlaza(placed, layout.westSide(), gap);
        CampShape.Side towerSide = layout.westSide()
                ? CampShape.Side.EAST : CampShape.Side.WEST;
        CampShape base = CampModuleGrid.courtyard(placed, radius, gap, null, plaza);
        CampShape shape = CampModuleGrid.courtyard(placed, radius, gap, towerSide, plaza);
        CampWatchtowerLayout tower = CampWatchtowerLayout.pocket(shape, towerSide);
        CampShape.Segment gateWall = gateWall(shape);
        int gateZ = gateWall != null ? gateWall.fixed() : shape.maxZ();
        int gateX = gateWall != null ? gateCellX(gateWall, radius) : radius;
        CampWallPlan wall = CampWallPlan.of(shape, new Random(seed), gateX, gateZ, tower);
        CampShape.Rect plot = CampModuleGrid.treePlot(shape, towerSide, plaza.z());
        return new Scene(layout, radius, placed, plaza, base, shape, towerSide, tower, wall, plot);
    }

    /** Самый длинный южный отрезок: на нём стоят ворота. */
    private static CampShape.Segment gateWall(CampShape shape) {
        CampShape.Segment best = null;
        for (CampShape.Segment segment : shape.segments()) {
            if (segment.side() != CampShape.Side.SOUTH
                    || segment.length() < CampWallPlan.GATE_WIDTH) {
                continue;
            }
            if (best == null || segment.length() > best.length()) {
                best = segment;
            }
        }
        return best;
    }

    /** Клетка стены для ворот: ближайшая к оси лагеря. */
    private static int gateCellX(CampShape.Segment wall, int radius) {
        int best = wall.from();
        int bestDistance = Integer.MAX_VALUE;
        for (int i = 0; i < wall.length(); i++) {
            int x = wall.xAt(i);
            int distance = Math.abs(x - radius);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = x;
            }
        }
        return best;
    }

    private record Scene(CampModuleGrid.Layout layout, int radius,
                         List<CampModuleGrid.ModuleCell> placed, CampShape.Rect plaza,
                         CampShape base, CampShape shape, CampShape.Side towerSide,
                         CampWatchtowerLayout tower, CampWallPlan wall, CampShape.Rect plot) {
    }
}
