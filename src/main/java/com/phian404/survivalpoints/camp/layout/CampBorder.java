package com.phian404.survivalpoints.camp.layout;

/**
 * Граница двора лагеря в мировых координатах.
 *
 * <p>Двор — квадрат {@code 2*radius+1} клетка, а забор идёт по его краю, поэтому
 * рабочая зона тоже квадратная. Круглое правило срезало углы двора: грядки,
 * стоящие в углу внутри забора, выпадали из фермерских задач.
 *
 * <p>Только арифметика над смещениями: ни блоков, ни уровня, поэтому правило
 * проверяется обычным JUnit-тестом.
 */
public final class CampBorder {

    private CampBorder() {
    }

    /**
     * Лежит ли клетка внутри двора.
     *
     * @param dx     смещение клетки от центра лагеря по X
     * @param dz     смещение клетки от центра лагеря по Z
     * @param radius радиус двора в клетках (забор на {@code |смещение| == radius})
     * @param inset  отступ внутрь от забора
     * @return {@code true}, если клетка не выходит за двор
     */
    public static boolean inside(int dx, int dz, int radius, int inset) {
        int limit = Math.max(0, radius - inset);
        return Math.abs(dx) <= limit && Math.abs(dz) <= limit;
    }

    /**
     * Лежит ли клетка на территории лагеря — во дворе или в полосе снаружи забора.
     *
     * <p>Двор остаётся рабочим квадратом ({@link #inside}), территория шире на
     * {@code margin} клеток с каждой стороны и задаёт бой стража: враг за её
     * пределами его не касается. Квадрат, а не круг, — забор тоже квадратный,
     * поэтому полоса вокруг него одинаковой ширины со всех сторон.
     *
     * @param dx     смещение клетки от центра лагеря по X
     * @param dz     смещение клетки от центра лагеря по Z
     * @param radius радиус двора в клетках (забор на {@code |смещение| == radius})
     * @param margin ширина полосы снаружи забора в клетках
     * @return {@code true}, если клетка в пределах территории
     */
    public static boolean territory(int dx, int dz, int radius, int margin) {
        return inside(dx, dz, radius + Math.max(0, margin), 0);
    }
}
