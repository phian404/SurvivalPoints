package com.phian404.survivalpoints.camp.layout;

/**
 * Габарит модуля, посаженный на точку размещения.
 *
 * <p>Только арифметика в клетках: по точке и размерам шаблона даёт колонки,
 * которые этот шаблон займёт. Сами блоки ставит генератор, поэтому расчёт
 * проверяется обычным JUnit-тестом.
 */
public final class CampModuleFootprint {

    private CampModuleFootprint() {
    }

    /**
     * Замкнутый прямоугольник колонок.
     *
     * @param minX западная граница включительно
     * @param maxX восточная граница включительно
     * @param minZ северная граница включительно
     * @param maxZ южная граница включительно
     */
    public record Bounds(int minX, int maxX, int minZ, int maxZ) {

        /** Число колонок по X. */
        public int width() {
            return this.maxX - this.minX + 1;
        }

        /** Число колонок по Z. */
        public int depth() {
            return this.maxZ - this.minZ + 1;
        }

        /**
         * Входит ли колонка в габарит.
         *
         * @param x координата по X
         * @param z координата по Z
         * @return {@code true}, если колонка внутри
         */
        public boolean contains(int x, int z) {
            return x >= this.minX && x <= this.maxX && z >= this.minZ && z <= this.maxZ;
        }
    }

    /**
     * Габарит с центром в заданной точке.
     *
     * <p>Размеры берутся как {@code max - min} из габарита шаблона. Чётный
     * такой размер даёт нечётную ширину (шаблон 9×9 — это {@code span = 8},
     * девять колонок): центр попадает в середину, а лишняя клетка при
     * нечётном {@code span} уходит на восток и юг.
     *
     * @param centerX центр по X
     * @param centerZ центр по Z
     * @param spanX   {@code max - min} габарита шаблона по X
     * @param spanZ   {@code max - min} габарита шаблона по Z
     * @return границы колонок
     */
    public static Bounds centered(int centerX, int centerZ, int spanX, int spanZ) {
        return new Bounds(centerX - spanX / 2, centerX + (spanX + 1) / 2,
                centerZ - spanZ / 2, centerZ + (spanZ + 1) / 2);
    }
}
