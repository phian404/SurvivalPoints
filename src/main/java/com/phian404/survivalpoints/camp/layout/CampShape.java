package com.phian404.survivalpoints.camp.layout;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Форма двора лагеря: множество клеток и его обвод.
 *
 * <p>Двор больше не обязательно квадрат: клетки складываются из модулей,
 * площадки у костра и зазора, а забор идёт по внешнему обводу. Обвод не
 * трассируется ломаной: клетка, у которой сосед по стороне пуст, даёт грань,
 * направленную наружу, а непрерывные грань-клетки одного направления
 * склеиваются в {@link Segment}. По отрезку потом раскладываются опоры.
 *
 * <p>Только арифметика в клетках: ни блоков, ни уровня, как и в остальных
 * классах пакета.
 */
public final class CampShape {

    /** Направление наружу для грани обвода. */
    public enum Side {
        NORTH(0, -1),
        SOUTH(0, 1),
        WEST(-1, 0),
        EAST(1, 0);

        private final int dx;
        private final int dz;

        Side(int dx, int dz) {
            this.dx = dx;
            this.dz = dz;
        }

        public int dx() {
            return this.dx;
        }

        public int dz() {
            return this.dz;
        }

        /** Грань идёт вдоль X (северная или южная стена). */
        public boolean runsAlongX() {
            return this.dz != 0;
        }
    }

    /** Прямоугольник клеток: угол {@code (x, z)} и размеры. */
    public record Rect(int x, int z, int width, int depth) {
        public Rect {
            if (width <= 0 || depth <= 0) {
                throw new IllegalArgumentException("пустой прямоугольник " + width + "x" + depth);
            }
        }
    }

    /**
     * Прямой пролёт обвода.
     *
     * @param side  направление наружу
     * @param fixed координата линии: Z для северной и южной стены, X для западной и восточной
     * @param from  первая клетка отрезка по линии
     * @param to    последняя клетка отрезка по линии (включительно)
     */
    public record Segment(Side side, int fixed, int from, int to) {
        public Segment {
            if (from > to) {
                int swap = from;
                from = to;
                to = swap;
            }
        }

        /** Длина отрезка в клетках (число клеток, а не пролётов между ними). */
        public int length() {
            return this.to - this.from + 1;
        }

        /** Координата X клетки отрезка по её номеру. */
        public int xAt(int index) {
            return this.side.runsAlongX() ? this.from + index : this.fixed;
        }

        /** Координата Z клетки отрезка по её номеру. */
        public int zAt(int index) {
            return this.side.runsAlongX() ? this.fixed : this.from + index;
        }
    }

    private final Set<Long> cells;
    private final int minX;
    private final int maxX;
    private final int minZ;
    private final int maxZ;
    private final List<Segment> segments;

    private CampShape(Set<Long> cells) {
        if (cells.isEmpty()) {
            throw new IllegalArgumentException("пустая форма двора");
        }
        this.cells = Set.copyOf(cells);
        int left = Integer.MAX_VALUE;
        int right = Integer.MIN_VALUE;
        int near = Integer.MAX_VALUE;
        int far = Integer.MIN_VALUE;
        for (long key : cells) {
            left = Math.min(left, keyX(key));
            right = Math.max(right, keyX(key));
            near = Math.min(near, keyZ(key));
            far = Math.max(far, keyZ(key));
        }
        this.minX = left;
        this.maxX = right;
        this.minZ = near;
        this.maxZ = far;
        this.segments = List.copyOf(trace(cells));
    }

    /** Форма из объединения прямоугольников. */
    public static CampShape of(Collection<Rect> rects) {
        Set<Long> cells = new HashSet<>();
        for (Rect rect : rects) {
            for (int x = rect.x(); x < rect.x() + rect.width(); x++) {
                for (int z = rect.z(); z < rect.z() + rect.depth(); z++) {
                    cells.add(key(x, z));
                }
            }
        }
        return new CampShape(cells);
    }

    /** Форма из готового набора клеток (ключи {@link #key}). */
    public static CampShape ofCells(Collection<Long> keys) {
        return new CampShape(new HashSet<>(keys));
    }

    /**
     * Форма с зазором: каждая клетка расширяется на {@code gap} во все стороны,
     * включая диагонали, поэтому прямоугольники остаются прямоугольниками.
     */
    public CampShape withGap(int gap) {
        if (gap < 0) {
            throw new IllegalArgumentException("зазор не может быть отрицательным: " + gap);
        }
        if (gap == 0) {
            return this;
        }
        Set<Long> grown = new HashSet<>();
        for (long key : this.cells) {
            int x = keyX(key);
            int z = keyZ(key);
            for (int dx = -gap; dx <= gap; dx++) {
                for (int dz = -gap; dz <= gap; dz++) {
                    grown.add(key(x + dx, z + dz));
                }
            }
        }
        return new CampShape(grown);
    }

    /**
     * Форма с добавленным прямоугольником.
     *
     * <p>Нужна, когда участок двора вырезается уже по готовой форме: карман
     * под вышку и площадка под дерево пристраиваются к обводу после зазора,
     * иначе зазор раздувает их вместе с постройками и вышка встаёт в угол
     * площадки, а не в её габарит.
     *
     * @param rect добавляемые клетки
     * @return форма, в которой прямоугольник есть целиком
     */
    public CampShape withRect(Rect rect) {
        Set<Long> grown = new HashSet<>(this.cells);
        for (int x = rect.x(); x < rect.x() + rect.width(); x++) {
            for (int z = rect.z(); z < rect.z() + rect.depth(); z++) {
                grown.add(key(x, z));
            }
        }
        return new CampShape(grown).withHolesFilled();
    }

    public boolean contains(int x, int z) {
        return this.cells.contains(key(x, z));
    }

    /**
     * Форма без внутренних пустот: пустые клетки, до которых нельзя дойти
     * снаружи, становятся дворовыми.
     *
     * <p>Пустота внутри обвода оборачивается бедой при генерации: забор
     * обводит её отдельным кольцом, и во дворе появляется отсек, к которому
     * нет прохода, а на его краю — второй ряд столбов и проволоки. Залить
     * такой отсек двором дешевле, чем тянуть вокруг него стену.
     *
     * @return та же форма, если пустот нет, иначе форма с залитыми пустотами
     */
    public CampShape withHolesFilled() {
        int originX = this.minX - 1;
        int originZ = this.minZ - 1;
        int width = this.maxX - this.minX + 3;
        int depth = this.maxZ - this.minZ + 3;
        boolean[] reached = new boolean[width * depth];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int x = 0; x < width; x++) {
            addOutsideCells(queue, reached, originX, originZ, width, depth, x, 0);
            addOutsideCells(queue, reached, originX, originZ, width, depth, x, depth - 1);
        }
        for (int z = 0; z < depth; z++) {
            addOutsideCells(queue, reached, originX, originZ, width, depth, 0, z);
            addOutsideCells(queue, reached, originX, originZ, width, depth, width - 1, z);
        }
        while (!queue.isEmpty()) {
            int index = queue.remove();
            int x = index % width;
            int z = index / width;
            addOutsideCells(queue, reached, originX, originZ, width, depth, x + 1, z);
            addOutsideCells(queue, reached, originX, originZ, width, depth, x - 1, z);
            addOutsideCells(queue, reached, originX, originZ, width, depth, x, z + 1);
            addOutsideCells(queue, reached, originX, originZ, width, depth, x, z - 1);
        }
        Set<Long> filled = null;
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                int worldX = originX + x;
                int worldZ = originZ + z;
                if (contains(worldX, worldZ) || reached[z * width + x]) {
                    continue;
                }
                if (filled == null) {
                    filled = new HashSet<>(this.cells);
                }
                filled.add(key(worldX, worldZ));
            }
        }
        return filled == null ? this : new CampShape(filled);
    }

    /**
     * Отметить пустую клетку как достижимую снаружи и поставить её в очередь.
     *
     * <p>Координаты — локальные в рамке обхода; в мировые их переводит
     * {@code originX}/{@code originZ}.
     */
    private void addOutsideCells(ArrayDeque<Integer> queue, boolean[] reached,
                                 int originX, int originZ, int width, int depth,
                                 int localX, int localZ) {
        if (localX < 0 || localZ < 0 || localX >= width || localZ >= depth) {
            return;
        }
        int index = localZ * width + localX;
        if (reached[index] || contains(originX + localX, originZ + localZ)) {
            return;
        }
        reached[index] = true;
        queue.add(index);
    }

    public int cellCount() {
        return this.cells.size();
    }

    public int minX() {
        return this.minX;
    }

    public int maxX() {
        return this.maxX;
    }

    public int minZ() {
        return this.minZ;
    }

    public int maxZ() {
        return this.maxZ;
    }

    /** Обвод: отрезки в порядке север → юг → запад → восток, внутри — по линиям. */
    public List<Segment> segments() {
        return this.segments;
    }

    /** Сколько клеток обвода (по одной грани на клетку и сторону). */
    public int perimeter() {
        int sum = 0;
        for (Segment segment : this.segments) {
            sum += segment.length();
        }
        return sum;
    }

    /** Есть ли у клетки сосед внутри формы. */
    public boolean isBoundary(int x, int z) {
        return contains(x, z) && (!contains(x + 1, z) || !contains(x - 1, z)
                || !contains(x, z + 1) || !contains(x, z - 1));
    }

    private static List<Segment> trace(Set<Long> cells) {
        List<Segment> segments = new ArrayList<>();
        for (Side side : Side.values()) {
            Map<Integer, List<Integer>> lines = new TreeMap<>();
            for (long key : cells) {
                int x = keyX(key);
                int z = keyZ(key);
                if (cells.contains(key(x + side.dx(), z + side.dz()))) {
                    continue;
                }
                int fixed = side.runsAlongX() ? z : x;
                int along = side.runsAlongX() ? x : z;
                lines.computeIfAbsent(fixed, ignored -> new ArrayList<>()).add(along);
            }
            for (Map.Entry<Integer, List<Integer>> line : lines.entrySet()) {
                List<Integer> along = line.getValue();
                along.sort(Integer::compareTo);
                int start = along.get(0);
                int previous = start;
                for (int i = 1; i < along.size(); i++) {
                    int current = along.get(i);
                    if (current != previous + 1) {
                        segments.add(new Segment(side, line.getKey(), start, previous));
                        start = current;
                    }
                    previous = current;
                }
                segments.add(new Segment(side, line.getKey(), start, previous));
            }
        }
        return segments;
    }

    /** Клетки формы в координатах X и Z, в порядке обхода множества. */
    public List<int[]> cells() {
        List<int[]> out = new ArrayList<>(this.cells.size());
        for (long key : this.cells) {
            out.add(new int[]{keyX(key), keyZ(key)});
        }
        return out;
    }

    /** Ключи клеток формы — для сохранения и сборки обратно через {@link #ofCells}. */
    public long[] keys() {
        long[] out = new long[this.cells.size()];
        int i = 0;
        for (long key : this.cells) {
            out[i++] = key;
        }
        return out;
    }

    /** Ключ клетки — общий формат для {@link #ofCells} и сохранения. */
    public static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }

    /** Форма из сохранённых ключей. */
    public static CampShape ofKeys(long[] keys) {
        Set<Long> cells = new HashSet<>(keys.length * 2);
        for (long key : keys) {
            cells.add(key);
        }
        return new CampShape(cells);
    }

    public static int keyX(long key) {
        return (int) (key >> 32);
    }

    public static int keyZ(long key) {
        return (int) key;
    }
}
