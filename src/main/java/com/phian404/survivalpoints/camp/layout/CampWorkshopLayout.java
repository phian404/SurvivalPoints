package com.phian404.survivalpoints.camp.layout;

import java.util.ArrayList;
import java.util.List;

/**
 * Раскладка комнат мастерской по шаблонам.
 *
 * <p>Одиночная комната — открытый навес 5×5 ({@code workshop_lvl1}). Угловой
 * шаблон ({@code workshop_corner}) — три такие комнаты буквой Г: северо-западная,
 * юго-западная и юго-восточная, свободна северо-восточная четверть габарита
 * 9×9. Мастерская с верстаками — юго-восточная комната шаблона.
 */
public final class CampWorkshopLayout {

    /** Сторона углового шаблона: три комнаты 5×5, две общие опоры. */
    public static final int CORNER_SPAN = 2 * CampModuleGrid.MODULE_WIDTH - 1;

    private CampWorkshopLayout() {
    }

    /**
     * Кусок постройки: какой шаблон и куда.
     *
     * @param corner  {@code true} — угловой шаблон, {@code false} — одиночная комната
     * @param centerX центральная клетка по X
     * @param centerZ центральная клетка по Z
     */
    public record Piece(boolean corner, int centerX, int centerZ) {
    }

    /**
     * Разложить комнаты по шаблонам.
     *
     * @param rooms клетки комнат ({@link CampModuleGrid.Kind#WORKSHOP})
     * @return для буквы Г — один угловой кусок, иначе одиночная комната на каждую
     */
    public static List<Piece> pieces(List<CampModuleGrid.ModuleCell> rooms) {
        List<Piece> pieces = new ArrayList<>();
        if (isCorner(rooms)) {
            // Угловой шаблон центрируется на общей угловой опоре крайних комнат.
            int half = CORNER_SPAN / 2;
            pieces.add(new Piece(true, minX(rooms) + half, minZ(rooms) + half));
            return pieces;
        }
        for (CampModuleGrid.ModuleCell room : rooms) {
            pieces.add(new Piece(false, room.centerX(), room.centerZ()));
        }
        return pieces;
    }

    /**
     * Комнаты стоят ровно той буквой Г, что в угловом шаблоне.
     *
     * <p>Шаблон не зеркалится, поэтому порядок комнат важен: северо-западная,
     * юго-западная и юго-восточная, а свободна северо-восточная четверть.
     * Раскладка строит три комнаты именно так ({@link CampModuleGrid#compose}),
     * но проверка остаётся: при другом порядке безопаснее поставить одиночные
     * комнаты, чем шаблон, у которого верстаки окажутся у чужой стены.
     */
    private static boolean isCorner(List<CampModuleGrid.ModuleCell> rooms) {
        if (rooms.size() != 3) {
            return false;
        }
        int minX = minX(rooms);
        int minZ = minZ(rooms);
        int maxX = minX + CampModuleGrid.PITCH;
        int maxZ = minZ + CampModuleGrid.PITCH;
        boolean northWest = false;
        boolean southWest = false;
        boolean southEast = false;
        for (CampModuleGrid.ModuleCell room : rooms) {
            northWest |= room.x() == minX && room.z() == minZ;
            southWest |= room.x() == minX && room.z() == maxZ;
            southEast |= room.x() == maxX && room.z() == maxZ;
        }
        return northWest && southWest && southEast;
    }

    private static int minX(List<CampModuleGrid.ModuleCell> rooms) {
        return rooms.stream().mapToInt(CampModuleGrid.ModuleCell::x).min().orElse(0);
    }

    private static int minZ(List<CampModuleGrid.ModuleCell> rooms) {
        return rooms.stream().mapToInt(CampModuleGrid.ModuleCell::z).min().orElse(0);
    }
}
