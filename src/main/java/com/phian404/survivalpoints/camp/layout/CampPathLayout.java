package com.phian404.survivalpoints.camp.layout;

import java.util.ArrayList;
import java.util.List;

/**
 * Дорожки двора в локальной сетке лагеря.
 *
 * <p>Только арифметика: откуда и докуда идёт отрезок. Постановка блоков и
 * защита габаритов модулей остаются в генераторе, поэтому рисунок дорожек
 * можно проверить обычным JUnit-тестом.
 *
 * <p>Все координаты — локальные клетки двора; перенос в мир делает генератор
 * тем же поворотом, что и для остальной геометрии.
 */
public final class CampPathLayout {

    /** Сдвиг входа фермы от центра её габарита по Z (в клетках). */
    public static final int FARM_ENTRANCE_OFFSET = 5;

    private CampPathLayout() {
    }

    /**
     * Клетка дорожки в локальной сетке.
     *
     * @param x координата по X
     * @param z координата по Z
     */
    public record Cell(int x, int z) {
    }

    /**
     * Отрезок от ворот внутрь двора, шириной два блока.
     *
     * <p>Идёт по колонке створки и клетке рядом с ней — как тропинки в
     * шаблонах модулей.
     *
     * @param gateX  колонка ворот
     * @param side   сторона двора в клетках
     * @param radioZ строка радио-якоря, до которой идёт отрезок
     * @return клетки от ворот к центру
     */
    public static List<Cell> gateToRadio(int gateX, int side, int radioZ) {
        List<Cell> cells = new ArrayList<>();
        for (int z = side - 1; z >= radioZ; z--) {
            cells.add(new Cell(gateX, z));
        }
        return cells;
    }

    /**
     * Подход к воротам снаружи, шириной в три клетки.
     *
     * <p>Ворота в одну створку, поэтому внутри двора дорожка идёт одной
     * клеткой; снаружи она расширяется до трёх — так вход читается как
     * тропа, а не как щель в стене.
     *
     * @param gateX  колонка ворот
     * @param side   сторона двора в клетках (первая клетка снаружи — {@code side + 1})
     * @param length сколько клеток наружу выложить
     * @return клетки подхода по строкам от ворот наружу
     */
    public static List<Cell> approachOutside(int gateX, int side, int length) {
        List<Cell> cells = new ArrayList<>();
        for (int i = 1; i <= length; i++) {
            for (int dx = -1; dx <= 1; dx++) {
                cells.add(new Cell(gateX + dx, side + i));
            }
        }
        return cells;
    }

    /**
     * Поворот к оси фермы: две строки на уровне радио-якоря.
     *
     * @param radioX колонка радио
     * @param farmX  колонка центра фермы
     * @param radioZ строка радио-якоря
     * @return две строки клеток от радио до фермы
     */
    public static List<Cell> radioToFarm(int radioX, int farmX, int radioZ) {
        List<Cell> cells = new ArrayList<>();
        for (int x = radioX; x <= farmX; x++) {
            cells.add(new Cell(x, radioZ));
        }
        return cells;
    }

    /**
     * Отрезок от строк радио до входа фермы.
     *
     * <p>Начинается на строку выше второй строки поворота: она уже проложена
     * шагом 2, и здесь идёт только оставшийся отрезок.
     *
     * @param farmX  колонка центра фермы
     * @param radioZ строка радио-якоря
     * @param farmZ  строка центра фермы
     * @return клетки от радио к входу фермы
     */
    public static List<Cell> radioToFarmEntrance(int farmX, int radioZ, int farmZ) {
        List<Cell> cells = new ArrayList<>();
        int entranceZ = farmZ + FARM_ENTRANCE_OFFSET;
        for (int z = radioZ - 1; z >= entranceZ; z--) {
            cells.add(new Cell(farmX, z));
        }
        return cells;
    }
}
