package com.phian404.survivalpoints.camp.layout;

import java.util.List;

/**
 * Клетки углового блока палаток: квадрат 7×7 (две плитки сетки модулей) и
 * четыре палатки по его углам, пятая — сразу за блоком со стороны центра.
 *
 * <p>Класс считает только смещения: где именно встанет блок, решает
 * {@code CampTents}, перебирая свободные места. Поэтому раскладку можно
 * проверить тестом без сервера.
 *
 * <p>Клетки — локальные, как у {@link CampShape}: {@code 0} — северо-западный
 * край двора. Центр палатки в клетке {@code (x, z)} занимает след 3×3.
 */
public final class CampTentBlock {

    /**
     * Сторона блока: меньше двух плиток 5×5, потому что двор 21×21 держит
     * свободные полосы по семь клеток.
     */
    public static final int BLOCK = 7;

    /** Сторона следа палатки. */
    public static final int TENT_SPAN = 3;

    private CampTentBlock() {
    }

    /**
     * Раскладка от северо-западной клетки блока.
     *
     * <p>Пятая палатка стоит за блоком: по X, если блок западнее центра
     * двора, иначе по Z. Оба направления возвращаются, чтобы вызывающий
     * выбрал свободное.
     *
     * @param x0      северо-западная клетка блока по X
     * @param z0      северо-западная клетка блока по Z
     * @param inwardX {@code +1}, если центр двора восточнее блока, иначе {@code -1}
     * @param inwardZ {@code +1}, если центр двора южнее блока, иначе {@code -1}
     * @return два варианта по пять клеток: пятая по X и пятая по Z
     */
    public static List<List<int[]>> layouts(int x0, int z0, int inwardX, int inwardZ) {
        int[][] corners = {
                {x0 + 1, z0 + 1},
                {x0 + BLOCK - 2, z0 + 1},
                {x0 + 1, z0 + BLOCK - 2},
                {x0 + BLOCK - 2, z0 + BLOCK - 2}};
        int midX = x0 + BLOCK / 2;
        int midZ = z0 + BLOCK / 2;
        int[] byX = {inwardX > 0 ? x0 + BLOCK + 1 : x0 - 2, midZ};
        int[] byZ = {midX, inwardZ > 0 ? z0 + BLOCK + 1 : z0 - 2};
        List<int[]> first = add(corners, byX);
        List<int[]> second = add(corners, byZ);
        return List.of(first, second);
    }

    private static List<int[]> add(int[][] corners, int[] fifth) {
        int[] a = corners[0];
        int[] b = corners[1];
        int[] c = corners[2];
        int[] d = corners[3];
        return List.of(a, b, c, d, fifth);
    }
}
