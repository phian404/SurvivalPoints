package com.phian404.survivalpoints.camp.layout;

import java.util.ArrayList;
import java.util.List;

/**
 * Палаточный проулок: прямоугольник 8×9, вдоль которого идёт дорожка-ствол с
 * ветками к пяти палаткам — три палатки западнее ствола, две восточнее.
 *
 * <p>Раскладка повторяет схему с несколькими палатками у одного прохода:
 * ствол тянется по оси блока, к западным палаткам от него отходят короткие
 * ветки, восточные стоят вплотную к стволу. Палатки смотрят входом на ствол,
 * а не в забор. Бочка стоит в западном ряду между средней и нижней палатками.
 *
 * <p>Класс считает только смещения в локальных клетках двора (как
 * {@link CampShape}): где именно встанет проулок, решает план лагеря, а
 * {@code CampTents} переносит клетки в мир через поворот планировки. Поэтому
 * раскладку можно проверить тестом без сервера.
 */
public final class CampTentBlock {

    /** Ширина блока: палатки 3 + ветка + ствол + палатки 3, без зазоров. */
    public static final int WIDTH = 8;

    /** Высота блока: три палатки западного ряда по три клетки. */
    public static final int HEIGHT = 9;

    /** Сторона следа палатки. */
    public static final int TENT_SPAN = 3;

    /** Ось ствола внутри блока. */
    private static final int TRUNK = 4;

    /** Колонка веток западного ряда. */
    private static final int BRANCH_WEST = TRUNK - 1;

    /** Колонка веток восточного ряда: от ствола к палаткам, что стоят вплотную. */
    private static final int BRANCH_EAST = TRUNK + 1;

    private CampTentBlock() {
    }

    /**
     * Пять палаток проулка.
     *
     * <p>Западный ряд стоит ровно одна под другой, восточные две палатки
     * сдвинуты на клетку вниз и вверх — так проулок читается как развилка, а
     * не как два независимых ряда.
     *
     * @param x0 северо-западная клетка блока
     * @param z0 северо-западная клетка блока
     * @return центры палаток: три западных, затем две восточных
     */
    public static List<int[]> tents(int x0, int z0) {
        return List.of(
                new int[]{x0 + 1, z0 + 1},
                new int[]{x0 + 1, z0 + 4},
                new int[]{x0 + 1, z0 + 7},
                new int[]{x0 + 6, z0 + 2},
                new int[]{x0 + 6, z0 + 6});
    }

    /**
     * Клетки дорожки: ствол по оси блока и ветки к палаткам обоих рядов.
     *
     * @param x0 северо-западная клетка блока
     * @param z0 северо-западная клетка блока
     * @return клетки под полотно дорожки
     */
    public static List<int[]> paths(int x0, int z0) {
        List<int[]> cells = new ArrayList<>(HEIGHT + 3);
        for (int z = 0; z < HEIGHT; z++) {
            cells.add(new int[]{x0 + TRUNK, z0 + z});
        }
        cells.add(new int[]{x0 + BRANCH_WEST, z0 + 1});
        cells.add(new int[]{x0 + BRANCH_WEST, z0 + 4});
        cells.add(new int[]{x0 + BRANCH_WEST, z0 + 7});
        // Восточные палатки стоят вплотную к стволу, и ветки у них нет вовсе:
        // вход открывался прямо на траву. Клетка перед входом — та же ветка,
        // только в одну клетку.
        cells.add(new int[]{x0 + BRANCH_EAST, z0 + 2});
        cells.add(new int[]{x0 + BRANCH_EAST, z0 + 6});
        return List.copyOf(cells);
    }

    /**
     * Бочка западного ряда: между средней и нижней палатками, у ветки.
     *
     * @param x0 северо-западная клетка блока
     * @param z0 северо-западная клетка блока
     * @return клетка бочки
     */
    public static int[] barrel(int x0, int z0) {
        return new int[]{x0 + BRANCH_WEST, z0 + 5};
    }

    /**
     * Ось ствола: палатки смотрят входом на неё.
     *
     * @param x0 северо-западная клетка блока
     * @return клетка оси по X
     */
    public static int trunkX(int x0) {
        return x0 + TRUNK;
    }
}
