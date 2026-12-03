package com.phian404.survivalpoints.camp.layout;

/**
 * Базовые клетки спавна жителей лагеря в локальной сетке.
 *
 * <p>Только арифметика от радиуса двора: ни сущностей, ни поиска безопасной
 * позиции. Поэтому раскладку можно проверять обычным JUnit-тестом.
 *
 * <p>Сетка лагеря — квадрат {@code 0..2*radius} по обеим осям: север
 * ({@code z = 0}) — дальняя от входа стена, юг ({@code z = 2*radius}) — ворота.
 * Клетка — базовая точка, от которой {@code CampPopulation} ищет безопасное
 * место для конкретной сущности.
 */
public final class CampPopulationLayout {

    private CampPopulationLayout() {
    }

    /**
     * Клетка в локальной сетке лагеря.
     *
     * @param x координата по X
     * @param z координата по Z
     */
    public record Cell(int x, int z) {

        /** Лежит ли клетка внутри двора со стороной {@code 2*radius}. */
        public boolean inside(int radius) {
            return this.x >= 0 && this.x <= radius * 2 && this.z >= 0 && this.z <= radius * 2;
        }
    }

    /** Лидер стоит у дальней стены, чуть восточнее центра. */
    public static Cell leaderCell(int radius) {
        return new Cell(radius - 2, radius + 2);
    }

    /** Фермер стоит в слоте фермы на востоке двора. */
    public static Cell farmerCell(int radius) {
        return new Cell(radius * 2 - 7, 10);
    }

    /** Страж появляется у ворот, на южной стороне двора. */
    public static Cell guardCell(int radius) {
        return new Cell(radius, radius * 2 - 1);
    }

    /**
     * Клетки обычных выживших: их число 1–2, клетки выдаются по порядку.
     *
     * @return клетки от ближней к центру до дальней
     */
    public static Cell[] survivorCells(int radius) {
        return new Cell[]{
                new Cell(radius - 3, radius - 3),
                new Cell(radius - 2, radius + 5)
        };
    }
}
