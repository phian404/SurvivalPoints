package com.phian404.survivalpoints.camp.layout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Расстановка опор по стене: пролёты между ними.
 *
 * <p>Только арифметика в клетках. Раньше опоры стояли строго через
 * {@link CampPerimeterLayout#POST_STEP}, и стена читалась как частокол с
 * одинаковым ритмом. Здесь пролёт выбирается из набора: между опорами
 * {@link #MIN_INTERVAL}..{@link #MAX_INTERVAL} клеток. Сумма пролётов всегда
 * равна стороне, а заданные точки (рама ворот) остаются опорами.
 */
public final class CampSpanLayout {

    /** Наименьший пролёт: опоры через 4 клетки, между ними 3 панели. */
    public static final int MIN_INTERVAL = 4;

    /** Наибольший пролёт: опоры через 6 клеток, между ними 5 панелей. */
    public static final int MAX_INTERVAL = 6;

    private CampSpanLayout() {
    }

    /**
     * Расстановка опор по одной стене.
     *
     * @param side  последняя клетка стены (сторона двора)
     * @param posts клетки опор по возрастанию, первая 0, последняя {@code side}
     */
    public record Spans(int side, int[] posts) {

        public Spans {
            if (posts.length < 2) {
                throw new IllegalArgumentException("стена без двух угловых опор");
            }
            if (posts[0] != 0 || posts[posts.length - 1] != side) {
                throw new IllegalArgumentException("крайние опоры должны стоять в углах");
            }
            for (int i = 1; i < posts.length; i++) {
                if (posts[i] <= posts[i - 1]) {
                    throw new IllegalArgumentException("опоры должны идти по возрастанию");
                }
            }
        }

        public boolean isPost(int cell) {
            return Arrays.binarySearch(posts, cell) >= 0;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Spans spans
                    && spans.side == side
                    && Arrays.equals(spans.posts, posts);
        }

        @Override
        public int hashCode() {
            return 31 * side + Arrays.hashCode(posts);
        }

        @Override
        public String toString() {
            return "Spans[side=" + side + ", posts=" + Arrays.toString(posts) + "]";
        }

        /** Длины пролётов между соседними опорами. */
        public int[] intervals() {
            int[] out = new int[posts.length - 1];
            for (int i = 1; i < posts.length; i++) {
                out[i - 1] = posts[i] - posts[i - 1];
            }
            return out;
        }

        /** Клетки панелей: всё, что не опора. */
        public int[] panelCells() {
            List<Integer> cells = new ArrayList<>();
            for (int i = 0; i <= side; i++) {
                if (!isPost(i)) {
                    cells.add(i);
                }
            }
            return cells.stream().mapToInt(Integer::intValue).toArray();
        }

        /** Индекс пролёта, в который попадает клетка (0 — крайний левый). */
        public int intervalAt(int cell) {
            for (int i = 1; i < posts.length; i++) {
                if (cell > posts[i - 1] && cell < posts[i]) {
                    return i - 1;
                }
            }
            return -1;
        }
    }

    /** Равномерная расстановка — прежнее поведение забора. */
    public static Spans uniform(int side, int step) {
        int[] posts = new int[side / step + 1];
        for (int i = 0; i < posts.length; i++) {
            posts[i] = i * step;
        }
        return new Spans(side, posts);
    }

    /**
     * Расстановка с пролётами из набора, по сиду.
     *
     * @param side  сторона двора
     * @param fixed клетки, которые обязаны остаться опорами (рама ворот)
     * @param random источник случайности
     * @return расстановка, у которой сумма пролётов равна стороне
     */
    public static Spans adaptive(int side, int[] fixed, Random random) {
        List<Integer> anchors = new ArrayList<>();
        anchors.add(0);
        for (int cell : Arrays.stream(fixed).sorted().toArray()) {
            if (cell > 0 && cell < side && !anchors.contains(cell)) {
                anchors.add(cell);
            }
        }
        if (!anchors.contains(side)) {
            anchors.add(side);
        }
        List<Integer> posts = new ArrayList<>();
        posts.add(0);
        for (int i = 1; i < anchors.size(); i++) {
            int from = anchors.get(i - 1);
            int to = anchors.get(i);
            for (int length : tile(to - from, random)) {
                posts.add(posts.get(posts.size() - 1) + length);
            }
        }
        return new Spans(side, posts.stream().mapToInt(Integer::intValue).toArray());
    }

    /**
     * Разбить отрезок на пролёты из набора.
     *
     * <p>Если длина не раскладывается (короче одного пролёта или ровно 7), она
     * становится одним пролётом: сумма важнее ровного ритма, иначе стена не
     * сойдётся со стороной двора.
     */
    static List<Integer> tile(int length, Random random) {
        List<Integer> out = new ArrayList<>();
        if (length <= 0) {
            return out;
        }
        int count = (length + MAX_INTERVAL - 1) / MAX_INTERVAL;
        if (count * MIN_INTERVAL > length) {
            count = length / MIN_INTERVAL;
        }
        if (count == 0 || count * MAX_INTERVAL < length) {
            out.add(length);
            return out;
        }
        int[] parts = new int[count];
        Arrays.fill(parts, MIN_INTERVAL);
        List<Integer> expandable = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            expandable.add(i);
        }
        int rest = length - count * MIN_INTERVAL;
        while (rest > 0 && !expandable.isEmpty()) {
            int pick = random.nextInt(expandable.size());
            int index = expandable.get(pick);
            parts[index]++;
            rest--;
            if (parts[index] >= MAX_INTERVAL) {
                expandable.remove(pick);
            }
        }
        for (int part : parts) {
            out.add(part);
        }
        return out;
    }
}
