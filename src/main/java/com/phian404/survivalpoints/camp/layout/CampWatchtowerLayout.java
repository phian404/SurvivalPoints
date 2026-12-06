package com.phian404.survivalpoints.camp.layout;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Место вышки в линии забора.
 *
 * <p>Вышка врезана в стену, а не стоит в углу: её квадрат целиком лежит во
 * дворе, внешний ряд клеток совпадает с линией стены, и забор на этих пяти
 * клетках не ставится — его продолжают собственные стены вышки. Поэтому
 * снаружи вышка видна как участок стены выше забора, а внутрь двора выдаётся
 * на четыре клетки.
 *
 * <p>Место выбирается сидом среди свободных участков всех четырёх стен:
 * клетки модулей, костра и рамы ворот заняты. Угол — запасной вариант, когда
 * двор тесен: обычные участки предпочитаются.
 *
 * <p>Только арифметика в клетках двора: ни блоков, ни уровня.
 */
public final class CampWatchtowerLayout {

    /** Сторона квадрата, который занимает вышка (шаблон {@code 5×8×5}). */
    public static final int FOOTPRINT = 5;

    private static final int HALF = FOOTPRINT / 2;

    private final CampPerimeterLayout.Wall wall;
    private final int along;
    private final int last;

    private CampWatchtowerLayout(CampPerimeterLayout.Wall wall, int along, int last) {
        this.wall = wall;
        this.along = along;
        this.last = last;
    }

    /**
     * Выбрать свободное место для вышки.
     *
     * @param last    последняя клетка двора (сторона минус один)
     * @param blocked занятые клетки модулей, костра и ворот
     * @param seed    сид выбора места
     * @return место вышки
     */
    public static CampWatchtowerLayout choose(int last, Set<Long> blocked, long seed) {
        List<CampWatchtowerLayout> free = new ArrayList<>();
        List<CampWatchtowerLayout> corners = new ArrayList<>();
        for (CampPerimeterLayout.Wall wall : CampPerimeterLayout.Wall.values()) {
            for (int along = HALF; along <= last - HALF; along++) {
                CampWatchtowerLayout tower = new CampWatchtowerLayout(wall, along, last);
                if (tower.hits(blocked) || tower.hugsCorner()) {
                    continue;
                }
                if (tower.touchesCorner()) {
                    corners.add(tower);
                } else {
                    free.add(tower);
                }
            }
        }
        List<CampWatchtowerLayout> pool = free.isEmpty() ? corners : free;
        if (pool.isEmpty()) {
            throw new IllegalArgumentException("во дворе " + (last + 1) + " клеток нет места вышке");
        }
        return pool.get(new Random(seed).nextInt(pool.size()));
    }

    /** Ключ клетки двора для {@link #choose(int, Set, long)}. */
    public static long cellKey(int lx, int lz) {
        return ((long) lx << 32) | (lz & 0xFFFFFFFFL);
    }

    /** Стена, в которую врезана вышка. */
    public CampPerimeterLayout.Wall wall() {
        return this.wall;
    }

    /** Центральная клетка вышки по X. */
    public int centerX() {
        return switch (this.wall) {
            case NORTH, SOUTH -> this.along;
            case WEST -> HALF;
            case EAST -> this.last - HALF;
        };
    }

    /** Центральная клетка вышки по Z. */
    public int centerZ() {
        return switch (this.wall) {
            case NORTH -> HALF;
            case SOUTH -> this.last - HALF;
            case WEST, EAST -> this.along;
        };
    }

    /** Входит ли клетка двора в квадрат вышки. */
    public boolean covers(int lx, int lz) {
        return switch (this.wall) {
            case NORTH -> inRange(lx, this.along) && lz >= 0 && lz <= HALF * 2;
            case SOUTH -> inRange(lx, this.along) && lz >= this.last - HALF * 2 && lz <= this.last;
            case WEST -> lx >= 0 && lx <= HALF * 2 && inRange(lz, this.along);
            case EAST -> lx >= this.last - HALF * 2 && lx <= this.last && inRange(lz, this.along);
        };
    }

    /** Клетка стены занята вышкой: забор здесь не ставится. */
    public boolean onWall(CampPerimeterLayout.Wall wall, int index) {
        return switch (wall) {
            case NORTH -> covers(index, 0);
            case SOUTH -> covers(index, this.last);
            case WEST -> covers(0, index);
            case EAST -> covers(this.last, index);
        };
    }

    private boolean touchesCorner() {
        return covers(0, 0) || covers(this.last, 0) || covers(0, this.last)
                || covers(this.last, this.last);
    }

    /**
     * Квадрат стоит через клетку от угла, не накрывая его.
     *
     * <p>Угловая опора периметра остаётся на месте всегда, а нога вышки в
     * соседней с ней клетке встала бы рядом второй колонной. Место с углом
     * накрытым ({@link #touchesCorner()}) этим не запрещено: там нога сама
     * заменяет угловую опору.
     */
    private boolean hugsCorner() {
        return !touchesCorner()
                && (this.along - HALF == 1 || this.along + HALF == this.last - 1);
    }

    private boolean hits(Set<Long> blocked) {
        for (int lx = this.centerX() - HALF; lx <= this.centerX() + HALF; lx++) {
            for (int lz = this.centerZ() - HALF; lz <= this.centerZ() + HALF; lz++) {
                if (blocked.contains(cellKey(lx, lz))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean inRange(int value, int center) {
        return Math.abs(value - center) <= HALF;
    }
}
