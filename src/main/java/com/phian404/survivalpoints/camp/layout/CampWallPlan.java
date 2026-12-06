package com.phian404.survivalpoints.camp.layout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeSet;

/**
 * Раскладка стены по обводу формы: опоры, панели, проволока и ворота.
 *
 * <p>Обвод {@link CampShape} разложен на прямые отрезки. На каждом отрезке
 * опоры стоят по его концам (они же углы двора) и через 5–6 клеток внутри:
 * длины пролётов считает {@link CampSpanLayout#tile}, поэтому сумма всегда
 * равна длине отрезка. Ворота занимают пять клеток посередине самого длинного
 * отрезка: две опоры, две глухие панели и проход.
 *
 * <p>Только арифметика в клетках: ни блоков, ни уровня, поэтому раскладка
 * проверяется обычным JUnit-тестом.
 */
public final class CampWallPlan {

    /** Ширина проёма вместе с опорами створек, в клетках. */
    public static final int GATE_WIDTH = 5;

    /**
     * Ворота: отрезок обвода и клетки проёма от опоры до опоры.
     *
     * @param segment отрезок, на котором стоят ворота
     * @param from    номер первой клетки проёма на отрезке
     * @param to      номер последней клетки проёма на отрезке
     */
    public record Gate(CampShape.Segment segment, int from, int to) {
        public Gate {
            if (to - from != GATE_WIDTH - 1) {
                throw new IllegalArgumentException("проём не в пять клеток: " + from + ".." + to);
            }
        }

        /** Номер клетки прохода: по ней нет ни панели, ни проволоки. */
        public int center() {
            return (this.from + this.to) / 2;
        }
    }

    private final CampShape shape;
    private final TreeSet<Long> posts;
    private final TreeSet<Long> panels;
    private final TreeSet<Long> wires;
    private final Map<Long, CampShape.Side> panelSides;
    private final Gate gate;

    private CampWallPlan(CampShape shape, TreeSet<Long> posts, TreeSet<Long> panels,
                         TreeSet<Long> wires, Map<Long, CampShape.Side> panelSides, Gate gate) {
        this.shape = shape;
        this.posts = posts;
        this.panels = panels;
        this.wires = wires;
        this.panelSides = Map.copyOf(panelSides);
        this.gate = gate;
    }

    /** Разложить стену по обводу. */
    public static CampWallPlan of(CampShape shape, Random random) {
        List<CampShape.Segment> segments = shape.segments();
        CampShape.Segment gateSegment = chooseGateSegment(segments);

        TreeSet<Long> posts = new TreeSet<>();
        TreeSet<Long> panels = new TreeSet<>();
        TreeSet<Long> wires = new TreeSet<>();
        Map<Long, CampShape.Side> sides = new HashMap<>();
        Gate gate = null;

        for (CampShape.Segment segment : segments) {
            int last = segment.length() - 1;
            int gateFrom = -1;
            int gateTo = -1;
            List<Integer> anchors = new ArrayList<>();
            anchors.add(0);
            if (segment.equals(gateSegment)) {
                gateFrom = (last - (GATE_WIDTH - 1)) / 2;
                gateTo = gateFrom + GATE_WIDTH - 1;
                anchors.add(gateFrom);
                anchors.add(gateTo);
                gate = new Gate(segment, gateFrom, gateTo);
            }
            anchors.add(last);
            anchors.sort(Integer::compareTo);
            for (int anchor : anchors) {
                posts.add(cellKey(segment, anchor));
            }
            for (int i = 1; i < anchors.size(); i++) {
                int start = anchors.get(i - 1);
                for (int span : CampSpanLayout.tile(anchors.get(i) - start, random)) {
                    start += span;
                    posts.add(cellKey(segment, start));
                }
            }
            for (int i = 0; i <= last; i++) {
                long key = cellKey(segment, i);
                if (posts.contains(key) || i == (gateFrom >= 0 ? gate.center() : -1)) {
                    continue;
                }
                panels.add(key);
                sides.putIfAbsent(key, segment.side());
                if (gateFrom < 0 || i < gateFrom || i > gateTo) {
                    wires.add(key);
                }
            }
        }
        return new CampWallPlan(shape, posts, panels, wires, sides, gate);
    }

    public CampShape shape() {
        return this.shape;
    }

    /** Ворота или {@code null}, если на обводе нет отрезка под проём. */
    public Gate gate() {
        return this.gate;
    }

    public boolean isPost(int x, int z) {
        return this.posts.contains(CampShape.key(x, z));
    }

    public boolean isPanel(int x, int z) {
        return this.panels.contains(CampShape.key(x, z));
    }

    public boolean isWire(int x, int z) {
        return this.wires.contains(CampShape.key(x, z));
    }

    /** Сторона наружу для панели; для клетки без панели — {@code null}. */
    public CampShape.Side sideOf(int x, int z) {
        return this.panelSides.get(CampShape.key(x, z));
    }

    public List<int[]> posts() {
        return unpack(this.posts);
    }

    public List<int[]> panels() {
        return unpack(this.panels);
    }

    public List<int[]> wires() {
        return unpack(this.wires);
    }

    private static CampShape.Segment chooseGateSegment(List<CampShape.Segment> segments) {
        CampShape.Segment chosen = null;
        for (CampShape.Segment segment : segments) {
            if (segment.length() < GATE_WIDTH) {
                continue;
            }
            if (chosen == null || segment.length() > chosen.length()) {
                chosen = segment;
            }
        }
        return chosen;
    }

    private static long cellKey(CampShape.Segment segment, int index) {
        return CampShape.key(segment.xAt(index), segment.zAt(index));
    }

    private static List<int[]> unpack(TreeSet<Long> keys) {
        List<int[]> cells = new ArrayList<>(keys.size());
        for (long key : keys) {
            cells.add(new int[] {(int) (key >> 32), (int) key});
        }
        return cells;
    }
}
