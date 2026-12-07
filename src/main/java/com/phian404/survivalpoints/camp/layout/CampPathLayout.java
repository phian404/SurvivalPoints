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

    /**
     * Сдвиг от центра фермы до строки перед входом (в клетках).
     *
     * <p>Модуль фермы — 5×5: от центра до южной стены 2 клетки, ещё одна
     * строка ложится уже снаружи габарита. Вход шаблона смотрит на юг, поэтому
     * дорожка подходит к ферме с юга и в её слот не заходит.
     */
    public static final int FARM_ENTRANCE_OFFSET = 3;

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
     * Отрезок от ворот внутрь двора.
     *
     * <p>Начинается строкой самих ворот ({@code z == side}), чтобы тропинка
     * легла и под створкой калитки, а не обрывалась за шаг до неё.
     *
     * @param gateX  колонка ворот
     * @param side   сторона двора в клетках (строка ворот)
     * @param heartZ строка, до которой идёт отрезок — южная клетка кольца костра
     * @return клетки от ворот к центру
     */
    public static List<Cell> gateToHeart(int gateX, int side, int heartZ) {
        List<Cell> cells = new ArrayList<>();
        for (int z = side; z >= heartZ; z--) {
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
     * Дорожка от костра к проулку палаток: буквой Г.
     *
     * <p>От южной клетки кольца костра вниз до строки под плацем, затем по
     * этой строке до ствола проулка. Строка под плацем — единственная, что
     * идёт до ствола мимо палаток: полог палатки накрывает три клетки, и
     * дорожка по краю плаца прошла бы прямо под ними. Ствол уже выложен
     * раскладкой палаток, поэтому последняя клетка встаёт вплотную к нему.
     * Раньше от центра двора к палаткам тропинки не было вовсе: дорожка
     * шла только от ворот к костру и к ферме.
     *
     * @param heartX колонка костра
     * @param heartZ южная клетка кольца костра
     * @param tentX  северо-западная клетка плаца палаток
     * @param tentZ  северо-западная клетка плаца палаток
     * @return клетки от костра до ствола проулка без повторов
     */
    public static List<Cell> heartToTents(int heartX, int heartZ, int tentX, int tentZ) {
        int trunkX = CampTentBlock.trunkX(tentX);
        int row = tentZ + CampTentBlock.HEIGHT;
        List<Cell> cells = new ArrayList<>();
        int stepZ = Integer.compare(row, heartZ);
        for (int z = heartZ; z != row; z += stepZ) {
            cells.add(new Cell(heartX, z));
        }
        int stepX = Integer.compare(trunkX, heartX);
        for (int x = heartX; x != trunkX + stepX; x += stepX) {
            cells.add(new Cell(x, row));
        }
        return cells;
    }

    /**
     * Ответвление от колонки ворот к входу фермы: буквой Г.
     *
     * <p>Сначала по колонке ворот до строки перед входом фермы, затем по этой
     * строке до оси фермы. Вход шаблона лежит на южной стене модуля, поэтому
     * последняя клетка встаёт вплотную к нему снаружи габарита.
     *
     * @param gateX колонка ворот
     * @param farmX колонка центра фермы
     * @param side  сторона двора в клетках
     * @param farmZ строка центра фермы
     * @return клетки от колонки ворот до оси фермы без повторов
     */
    public static List<Cell> gateToFarmEntrance(int gateX, int farmX, int side, int farmZ) {
        List<Cell> cells = new ArrayList<>();
        int row = farmZ + FARM_ENTRANCE_OFFSET;
        for (int z = side - 1; z >= row; z--) {
            cells.add(new Cell(gateX, z));
        }
        if (farmX != gateX) {
            int step = Integer.compare(farmX, gateX);
            for (int x = gateX + step; x != farmX + step; x += step) {
                cells.add(new Cell(x, row));
            }
        }
        return cells;
    }
}
