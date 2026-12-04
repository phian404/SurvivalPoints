package com.phian404.survivalpoints.camp.layout;

import java.util.ArrayList;
import java.util.List;

/**
 * Где стоят комнаты мастерской.
 *
 * <p>Каждая комната получает свой модуль 5×5 с верстаками. Угловая заготовка
 * владельца (`cornervariant`) — только образец: целиком в лагерь она не
 * вставляется, из неё взят один модуль.
 */
public final class CampWorkshopLayout {

    private CampWorkshopLayout() {
    }

    /**
     * Точка постановки модуля.
     *
     * @param x центральная клетка по X
     * @param z центральная клетка по Z
     */
    public record Placement(int x, int z) {
    }

    /**
     * По одной точке на комнату, в центре её клетки.
     *
     * @param rooms клетки комнат ({@link CampModuleGrid.Kind#WORKSHOP})
     * @return точки в порядке комнат раскладки
     */
    public static List<Placement> placements(List<CampModuleGrid.ModuleCell> rooms) {
        List<Placement> placements = new ArrayList<>();
        for (CampModuleGrid.ModuleCell room : rooms) {
            placements.add(new Placement(room.centerX(), room.centerZ()));
        }
        return placements;
    }
}
