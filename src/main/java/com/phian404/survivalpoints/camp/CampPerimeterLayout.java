package com.phian404.survivalpoints.camp;

/**
 * Раскладка клеток периметра лагеря в локальной сетке.
 *
 * <p>Только арифметика над индексами: ни блоков, ни уровня, ни состояния мира.
 * Поэтому раскладку можно проверять обычным JUnit-тестом, не поднимая сервер.
 *
 * <p>Локальная сетка — квадрат {@code 0..side} по обеим осям, где {@code side}
 * — сторона периметра в клетках. Север — {@code lz = 0}, юг —
 * {@code lz = side}; ворота стоят на южной стене.
 */
public final class CampPerimeterLayout {

    /** Шаг опор вдоль стены: каждая четвёртая клетка. */
    public static final int POST_STEP = 4;

    /** Сторона квадрата, который занимает вышка в углу. */
    public static final int WATCHTOWER_FOOTPRINT = 5;

    private CampPerimeterLayout() {
    }

    /** Клетка периметра, занятая опорой. */
    public static boolean isPostCell(int index) {
        return index % POST_STEP == 0;
    }

    /**
     * Клетка опоры у края проёма ворот.
     *
     * <p>Эти опоры выше остальной стены на блок и на ярусе 2 несут место под
     * верхний столб, поэтому проволока яруса 2 сюда не ставится.
     */
    public static boolean isGatePostCell(int index, int side) {
        int center = side / 2;
        return index == center - 2 || index == center + 2;
    }

    /**
     * Клетки южной стены внутри проёма ворот.
     *
     * <p>Готовые панели и проволока ярусов здесь не ставятся: крайние клетки
     * проёма получают сплошные панели на всех трёх ярусах, среднюю занимает
     * створка двери.
     */
    public static boolean isGateSpan(int index, int side) {
        int center = side / 2;
        return index >= center - 1 && index <= center + 1;
    }

    /**
     * Клетка углового квадрата, занятого вышкой.
     *
     * <p>Вышка стоит в юго-западном углу и занимает квадрат
     * {@code 0..WATCHTOWER_FOOTPRINT-1} по X и
     * {@code side-WATCHTOWER_FOOTPRINT+1..side} по Z. Её собственные стены
     * продолжают стены лагеря, поэтому периметр эти клетки пропускает.
     */
    public static boolean isWatchtowerCell(int lx, int lz, int side) {
        int max = WATCHTOWER_FOOTPRINT - 1;
        return lx <= max && lz >= side - max;
    }
}
