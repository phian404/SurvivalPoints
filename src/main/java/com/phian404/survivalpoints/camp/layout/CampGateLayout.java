package com.phian404.survivalpoints.camp.layout;

/**
 * Геометрия откатных ворот 3×3 в клетках относительно центра проёма.
 *
 * <p>Только арифметика: ни блоков, ни уровня. Створка занимает квадрат
 * {@value #LEAF_WIDTH}×{@value #LEAF_HEIGHT} клеток. Закрытая стоит в проёме
 * на линии стены, открытая уезжает на {@value #SLIDE_DISTANCE} клетки вбок
 * вдоль стены и на одну клетку внутрь двора — за стойку и сетчатые панели
 * стены, которые остаются перед ней. Балка-рельс лежит над проёмом на ярусе
 * {@code +3} и продолжается за стойку в сторону, куда уезжает створка.
 *
 * <p>Направление «вправо» берётся при взгляде на ворота снаружи: для
 * {@code faceDx, faceDz} это вектор {@code (faceDz, -faceDx)}. Поэтому
 * раскладка не зависит от того, куда повёрнуты ворота, и проверяется обычным
 * JUnit-тестом.
 */
public final class CampGateLayout {

    /** Ширина створки в клетках. */
    public static final int LEAF_WIDTH = 3;
    /** Высота створки в клетках. */
    public static final int LEAF_HEIGHT = 3;
    /** На сколько клеток створка уезжает вбок при открытии. */
    public static final int SLIDE_DISTANCE = 3;
    /** Ярус балки-рельса над нижней клеткой проёма. */
    public static final int RAIL_OFFSET_Y = 3;
    /** Сколько клеток занимает балка-рельс: три над проёмом и две за стойкой. */
    public static final int RAIL_CELLS = 5;
    /** Индекс клетки таблички на балке — центр над проёмом. */
    public static final int SIGN_RAIL_INDEX = 1;

    private CampGateLayout() {
    }

    /** Смещение «вправо» при взгляде снаружи. */
    public static int rightX(int faceDx, int faceDz) {
        return faceDz;
    }

    /** Смещение «вправо» при взгляде снаружи. */
    public static int rightZ(int faceDx, int faceDz) {
        return -faceDx;
    }

    /** Смещение «внутрь лагеря» — противоположно направлению наружу. */
    public static int insideX(int faceDx, int faceDz) {
        return -faceDx;
    }

    /** Смещение «внутрь лагеря» — противоположно направлению наружу. */
    public static int insideZ(int faceDx, int faceDz) {
        return -faceDz;
    }

    /**
     * Смещение клетки створки относительно центра проёма.
     *
     * @param column столбец 0..2 слева направо при взгляде снаружи
     * @param row    ярус 0..2 снизу вверх
     * @param open   открыта ли створка (сдвинута за панели стены)
     * @param faceDx шаг направления наружу по X
     * @param faceDz шаг направления наружу по Z
     * @return {@code {dx, dy, dz}}
     */
    public static int[] leafOffset(int column, int row, boolean open, int faceDx, int faceDz) {
        int rx = rightX(faceDx, faceDz);
        int rz = rightZ(faceDx, faceDz);
        int dx = (column - 1) * rx;
        int dz = (column - 1) * rz;
        if (open) {
            dx += SLIDE_DISTANCE * rx + insideX(faceDx, faceDz);
            dz += SLIDE_DISTANCE * rz + insideZ(faceDx, faceDz);
        }
        return new int[]{dx, row, dz};
    }

    /**
     * Смещение клетки балки-рельса относительно центра проёма.
     *
     * <p>Индексы 0..2 — клетки над проёмом (слева, центр, справа), 3 и 4 —
     * продолжение балки за правой стойкой. Клетка правой стойки (индекс 2
     * по смещению) занята наконечником с фонарём и в балку не входит.
     *
     * @param index 0..4
     * @param faceDx шаг направления наружу по X
     * @param faceDz шаг направления наружу по Z
     * @return {@code {dx, dy, dz}}
     */
    public static int[] railOffset(int index, int faceDx, int faceDz) {
        int lateral = switch (index) {
            case 0 -> -1;
            case 1 -> 0;
            case 2 -> 1;
            case 3 -> 3;
            case 4 -> 4;
            default -> throw new IllegalArgumentException("rail index " + index);
        };
        int rx = rightX(faceDx, faceDz);
        int rz = rightZ(faceDx, faceDz);
        return new int[]{lateral * rx, RAIL_OFFSET_Y, lateral * rz};
    }

    /**
     * Смещение наконечника с фонарём на стойке рамы.
     *
     * @param side -1 — левая стойка, +1 — правая
     * @param faceDx шаг направления наружу по X
     * @param faceDz шаг направления наружу по Z
     * @return {@code {dx, dy, dz}}
     */
    public static int[] postTipOffset(int side, int faceDx, int faceDz) {
        int rx = rightX(faceDx, faceDz);
        int rz = rightZ(faceDx, faceDz);
        return new int[]{side * 2 * rx, RAIL_OFFSET_Y, side * 2 * rz};
    }

    /**
     * Лежит ли клетка со смещением {@code (dx, dy, dz)} в проёме 3×3 на линии
     * стены.
     */
    public static boolean inOpening(int dx, int dy, int dz, int faceDx, int faceDz) {
        if (dy < 0 || dy >= LEAF_HEIGHT) {
            return false;
        }
        int lateral = dx * rightX(faceDx, faceDz) + dz * rightZ(faceDx, faceDz);
        int depth = dx * faceDx + dz * faceDz;
        return depth == 0 && lateral >= -1 && lateral <= 1;
    }
}
