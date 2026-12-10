package com.phian404.survivalpoints.camp.layout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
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
    private final Map<Long, CampShape.Side> cellSides;
    private final Gate gate;
    private final CampWatchtowerLayout tower;

    private CampWallPlan(CampShape shape, TreeSet<Long> posts, TreeSet<Long> panels,
                         TreeSet<Long> wires, Map<Long, CampShape.Side> cellSides, Gate gate,
                         CampWatchtowerLayout tower) {
        this.shape = shape;
        this.posts = posts;
        this.panels = panels;
        this.wires = wires;
        this.cellSides = Map.copyOf(cellSides);
        this.gate = gate;
        this.tower = tower;
    }

    /** Разложить стену по обводу: ворота посередине самого длинного отрезка. */
    public static CampWallPlan of(CampShape shape, Random random) {
        CampShape.Segment gateSegment = chooseGateSegment(shape.segments());
        return build(shape, random, gateSegment, -1, null);
    }

    /**
     * Разложить стену, закрепив ворота на клетке обвода.
     *
     * <p>Нужно, когда место ворот задаёт уже готовая планировка: проём
     * центрируется на указанной клетке, а не на целом отрезке.
     */
    public static CampWallPlan of(CampShape shape, Random random, int gateX, int gateZ) {
        Pin pin = pin(shape, gateX, gateZ);
        return build(shape, random, pin.segment(), pin.index(), null);
    }

    /**
     * Разложить стену с воротами в заданной клетке обвода.
     *
     * <p>Клетка закрепляет проём: так его ставят у южной стены по центру
     * двора, чтобы дорога от ворот шла прямо к костру.
     */
    public static CampWallPlan of(CampShape shape, Random random, int gateX, int gateZ,
                                  CampWatchtowerLayout tower) {
        Pin pin = pin(shape, gateX, gateZ);
        return build(shape, random, pin.segment(), pin.index(), tower);
    }

    /**
     * Разложить стену по обводу, выбирая ворота сами.
     *
     * <p>Проём ставится на самом длинном отрезке обвода: ворота любят широкий
     * фронт, и пролёт там всё равно делится опорами. Клетки вышки из выбора
     * исключаются — проём вплотную к её ногам сломал бы и то и другое.
     *
     * @param shape  форма двора
     * @param random сид лагеря
     * @param tower  место вышки или {@code null}
     * @return раскладка стены
     */
    public static CampWallPlan of(CampShape shape, Random random, CampWatchtowerLayout tower) {
        Pin pin = longestFreeSegment(shape, tower);
        if (pin == null) {
            return build(shape, random, null, -1, tower);
        }
        return build(shape, random, pin.segment(), pin.index(), tower);
    }

    private static Pin longestFreeSegment(CampShape shape, CampWatchtowerLayout tower) {
        Pin south = null;
        Pin any = null;
        for (CampShape.Segment segment : shape.segments()) {
            if (segment.length() < GATE_WIDTH) {
                continue;
            }
            if (tower != null && towerNear(tower, segment)) {
                continue;
            }
            if (any == null || segment.length() > any.segment().length()) {
                any = new Pin(segment, -1);
            }
            if (segment.side() == CampShape.Side.SOUTH
                    && (south == null || segment.length() > south.segment().length())) {
                south = new Pin(segment, -1);
            }
        }
        return south != null ? south : any;
    }

    private static boolean towerNear(CampWatchtowerLayout tower, CampShape.Segment segment) {
        for (int i = 0; i < segment.length(); i++) {
            if (tower.onWall(segment, i)) {
                return true;
            }
            if (i > 0 && tower.onWall(segment, i - 1)) {
                return true;
            }
        }
        return false;
    }

    private record Pin(CampShape.Segment segment, int index) {
    }

    private static Pin pin(CampShape shape, int x, int z) {
        for (CampShape.Segment segment : shape.segments()) {
            for (int i = 0; i < segment.length(); i++) {
                if (segment.xAt(i) == x && segment.zAt(i) == z) {
                    return new Pin(segment, i);
                }
            }
        }
        throw new IllegalArgumentException("клетки " + x + "," + z + " нет на обводе");
    }

    private static CampWallPlan build(CampShape shape, Random random,
                                      CampShape.Segment gateSegment, int gateIndex,
                                      CampWatchtowerLayout tower) {
        TreeSet<Long> posts = new TreeSet<>();
        TreeSet<Long> panels = new TreeSet<>();
        TreeSet<Long> wires = new TreeSet<>();
        Map<Long, CampShape.Side> sides = new HashMap<>();
        Gate gate = null;

        for (CampShape.Segment segment : shape.segments()) {
            int last = segment.length() - 1;
            int gateFrom = -1;
            int gateTo = -1;
            List<Integer> anchors = new ArrayList<>();
            TreeSet<Integer> anchorCells = new TreeSet<>();
            anchorCells.add(0);
            if (tower != null) {
                // Края квадрата вышки — границы пролётов на ЛЮБОМ отрезке,
                // который её задевает, а не только на её собственном. Иначе
                // последний столб перед ногой встаёт через клетку от неё, и
                // на стене оказываются две колонны подряд без панели между
                // ними. Якорь на краю квадрата снимает эту пару: пролёт
                // кончается ровно у ноги, а сама нога — клетка вышки.
                int firstCovered = -1;
                int lastCovered = -1;
                for (int i = 0; i <= last; i++) {
                    if (tower.covers(segment.xAt(i), segment.zAt(i))) {
                        if (firstCovered < 0) {
                            firstCovered = i;
                        }
                        lastCovered = i;
                    }
                }
                if (firstCovered >= 0) {
                    anchorCells.add(firstCovered);
                    anchorCells.add(lastCovered);
                }
            }
            if (segment.equals(gateSegment) && last >= GATE_WIDTH - 1) {
                int centered = (last - (GATE_WIDTH - 1)) / 2;
                gateFrom = gateIndex < 0 ? centered
                        : Math.max(0, Math.min(gateIndex - (GATE_WIDTH - 1) / 2,
                                last - (GATE_WIDTH - 1)));
                gateTo = gateFrom + GATE_WIDTH - 1;
                anchorCells.add(gateFrom);
                anchorCells.add(gateTo);
                gate = new Gate(segment, gateFrom, gateTo);
            }
            anchorCells.add(last);
            anchors.addAll(anchorCells);

            List<Integer> postIndices = new ArrayList<>(anchors);
            for (int i = 1; i < anchors.size(); i++) {
                int start = anchors.get(i - 1);
                for (int span : CampSpanLayout.tile(anchors.get(i) - start, random)) {
                    start += span;
                    postIndices.add(start);
                }
            }
            for (int index : postIndices) {
                if (towerBlocksPost(tower, segment, index, last)) {
                    continue;
                }
                if (redundantEndPost(shape, segment, index, last)) {
                    continue;
                }
                long key = cellKey(segment, index);
                posts.add(key);
                sides.putIfAbsent(key, segment.side());
                // Проволока идёт и над опорами: она накрывает столб на ярусе 2.
                // Раму проёма не трогаем — её опоры подняты до яруса 3, и
                // проволока легла бы внутрь столба.
                if (gateFrom < 0 || index < gateFrom || index > gateTo) {
                    wires.add(key);
                }
            }
            for (int i = 0; i <= last; i++) {
                long key = cellKey(segment, i);
                // Проём ворот остаётся за рамой: створка и полотно сетки по бокам
                // от неё ставятся отдельно, панель легла бы поверх сетки.
                if (posts.contains(key) || (gateFrom >= 0 && i >= gateFrom && i <= gateTo)) {
                    continue;
                }
                if (tower != null && tower.covers(segment.xAt(i), segment.zAt(i))) {
                    continue;
                }
                panels.add(key);
                sides.putIfAbsent(key, segment.side());
                if (gateFrom < 0 || i < gateFrom || i > gateTo) {
                    wires.add(key);
                }
            }
        }
        closeCornerSteps(shape, tower, gate, posts, panels, wires, sides);
        pruneLoosePanels(posts, panels, wires, sides);
        return new CampWallPlan(shape, posts, panels, wires, sides, gate, tower);
    }

    /**
     * Опора на конце отрезка, которую уже несёт соседняя стена.
     *
     * <p>Короткий выступ обвода в две клетки требует опор на обоих концах:
     * между ними нет ни одной панели, и на стене встают две колонны подряд.
     * Если сразу за концом отрезка по той же линии лежит клетка двора, линия
     * там продолжается — опора на конце лишняя, и на её месте встаёт панель.
     * Так выступ читается как «столб, панель, столб», а не как сдвоенный
     * столб. На выпуклом углу клетка за концом снаружи, и опора остаётся.
     *
     * @param shape   форма двора
     * @param segment отрезок
     * @param index   номер клетки на отрезке
     * @param last    номер последней клетки отрезка
     * @return {@code true}, если опору ставить не нужно
     */
    private static boolean redundantEndPost(CampShape shape, CampShape.Segment segment,
                                            int index, int last) {
        int step;
        if (index == 0) {
            step = -1;
        } else if (index == last) {
            step = 1;
        } else {
            return false;
        }
        return shape.contains(segment.xAt(index + step), segment.zAt(index + step));
    }

    /**
     * Закрыть диагональные стыки линии стены.
     *
     * <p>На ступени обвода отрезки сходятся углом через клетку: конец одного и
     * начало соседнего стоят по диагонали, а обе клетки поворота пустые. Пройти
     * сквозь такой стык нельзя, но снаружи он читается дырой в полотне: панель
     * кончается, следующая начинается наискосок. Дошиваем клетку поворота
     * опорой с проволокой — линия снова идёт только по ортогоналям.
     *
     * <p>Клетка поворота берётся внутри двора: там лежит пол и нет шаблона
     * вышки, поэтому опора ни над чем не висит. Если двор её не содержит, её
     * заняла вышка или через неё проходит проём ворот — берётся вторая клетка.
     */
    private static void closeCornerSteps(CampShape shape, CampWatchtowerLayout tower, Gate gate,
                                         TreeSet<Long> posts, TreeSet<Long> panels,
                                         TreeSet<Long> wires, Map<Long, CampShape.Side> sides) {
        Set<Long> gateCells = gateCells(gate);
        Set<Long> wall = new HashSet<>(posts);
        wall.addAll(panels);
        addTowerOutline(tower, shape, wall);
        List<long[]> corners = new ArrayList<>();
        for (long key : wall) {
            int x = CampShape.keyX(key);
            int z = CampShape.keyZ(key);
            for (int dx = -1; dx <= 1; dx += 2) {
                for (int dz = -1; dz <= 1; dz += 2) {
                    if (!wall.contains(CampShape.key(x + dx, z + dz))) {
                        continue;
                    }
                    if (wall.contains(CampShape.key(x + dx, z))
                            || wall.contains(CampShape.key(x, z + dz))) {
                        continue;
                    }
                    corners.add(new long[] {
                            cornerCell(shape, tower, gateCells, x, z, dx, dz), key});
                }
            }
        }
        for (long[] corner : corners) {
            long cell = corner[0];
            if (cell < 0) {
                continue;
            }
            if (!wall.add(cell)) {
                continue;
            }
            posts.add(cell);
            CampShape.Side side = sides.get(corner[1]) != null
                    ? sides.get(corner[1]) : neighbourSide(sides, cell);
            if (side != null) {
                sides.putIfAbsent(cell, side);
                wires.add(cell);
            }
            absorbEndPosts(cell, posts, panels, wires, sides);
        }
    }

    /**
     * Убрать столб, оказавшийся вплотную к угловой опоре.
     *
     * <p>Угол ступени встаёт между концом одного отрезка и началом соседнего,
     * и опора на конце оказывается через клетку от угловой — две колонны
     * подряд без панели между ними. Такая опора становится панелью: линия
     * стены продолжается до угла, а столб на углу остаётся один. Превращать
     * можно только опору, за которой по той же линии уже идёт панель, иначе
     * панель повиснет в воздухе.
     */
    private static void absorbEndPosts(long corner, TreeSet<Long> posts, TreeSet<Long> panels,
                                       TreeSet<Long> wires, Map<Long, CampShape.Side> sides) {
        int x = CampShape.keyX(corner);
        int z = CampShape.keyZ(corner);
        for (int[] step : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            long neighbour = CampShape.key(x + step[0], z + step[1]);
            if (!posts.contains(neighbour)) {
                continue;
            }
            long far = CampShape.key(x + step[0] * 2, z + step[1] * 2);
            if (!panels.contains(far)) {
                continue;
            }
            posts.remove(neighbour);
            panels.add(neighbour);
            wires.add(neighbour);
            CampShape.Side side = sides.get(far);
            if (side != null) {
                sides.putIfAbsent(neighbour, side);
            }
        }
    }

    /** Сторона любого соседа-стены: угловая клетка у тела вышки иначе без оси. */
    private static CampShape.Side neighbourSide(Map<Long, CampShape.Side> sides, long cell) {
        int x = CampShape.keyX(cell);
        int z = CampShape.keyZ(cell);
        int[][] around = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] step : around) {
            CampShape.Side side = sides.get(CampShape.key(x + step[0], z + step[1]));
            if (side != null) {
                return side;
            }
        }
        return null;
    }

    private static long cornerCell(CampShape shape, CampWatchtowerLayout tower, Set<Long> gateCells,
                                   int x, int z, int dx, int dz) {
        int[] alongX = {x + dx, z};
        int[] alongZ = {x, z + dz};
        int rankX = cornerRank(shape, tower, gateCells, alongX[0], alongX[1]);
        int rankZ = cornerRank(shape, tower, gateCells, alongZ[0], alongZ[1]);
        // Заплатка ставится только внутри двора. Снаружи она читается
        // отдельным столбом в поле, а не углом стены, и именно так выглядели
        // «лишние опоры» у вышки. Если обе клетки поворота снаружи, стык
        // закрывать нечем — и не нужно: там выпуклый угол.
        if (rankX != 0 && rankZ != 0) {
            return -1;
        }
        int[] pick = rankZ < rankX ? alongZ : alongX;
        return CampShape.key(pick[0], pick[1]);
    }

    /**
     * Насколько клетка годится в угол: сначала внутри двора и свободная, потом
     * внутри двора, в последнюю очередь снаружи. Клетки вышки и проёма ворот
     * не годятся вовсе: там стоит шаблон или рама, и заплатка легла бы поверх
     * ноги башни либо в створку.
     */
    private static int cornerRank(CampShape shape, CampWatchtowerLayout tower, Set<Long> gateCells,
                                  int x, int z) {
        if (gateCells.contains(CampShape.key(x, z))) {
            return Integer.MAX_VALUE;
        }
        if (tower != null && tower.covers(x, z)) {
            return Integer.MAX_VALUE;
        }
        return shape.contains(x, z) ? 0 : 2;
    }

    /**
     * Грани тела вышки — та же линия стены там, где квадрат вышел на обвод.
     *
     * <p>Их нет в {@code posts}/{@code panels}: план отдаёт эти клетки
     * шаблону, а генератор дошивает по обводу. Для поиска стыков они всё
     * равно стена, иначе угол у вышки выглядит разрывом линии.
     */
    private static void addTowerOutline(CampWatchtowerLayout tower, CampShape shape, Set<Long> wall) {
        if (tower == null) {
            return;
        }
        int half = CampWatchtowerLayout.FOOTPRINT / 2;
        for (int dz = -half; dz <= half; dz++) {
            for (int dx = -half; dx <= half; dx++) {
                int lx = tower.centerX() + dx;
                int lz = tower.centerZ() + dz;
                if (shape.contains(lx, lz) && shape.isBoundary(lx, lz)) {
                    wall.add(CampShape.key(lx, lz));
                }
            }
        }
    }

    private static Set<Long> gateCells(Gate gate) {
        if (gate == null) {
            return Set.of();
        }
        Set<Long> cells = new HashSet<>();
        for (int i = gate.from(); i <= gate.to(); i++) {
            cells.add(cellKey(gate.segment(), i));
        }
        return cells;
    }

    /**
     * Убрать панели и проволоку, повисшие без опоры по линии стены.
     *
     * <p>На ступени обвода два отрезка сходятся углом через клетку, и остаток
     * в одну клетку теряет опору (её снимает {@code towerBlocksPost}) — от
     * него остаётся панель, висящая в воздухе. Прогон повторяется, пока
     * находятся такие клетки: у неопёртого ряда панелей концы съедаются
     * подряд, и ряд исчезает целиком.
     */
    private static void pruneLoosePanels(TreeSet<Long> posts, TreeSet<Long> panels,
                                         TreeSet<Long> wires, Map<Long, CampShape.Side> sides) {
        boolean changed = true;
        while (changed) {
            changed = false;
            List<Long> loose = new ArrayList<>();
            for (long key : panels) {
                CampShape.Side side = sides.get(key);
                // Север и юг тянутся по X, запад и восток — по Z.
                int dx = side == null || side.dx() == 0 ? 1 : 0;
                int dz = dx == 1 ? 0 : 1;
                int x = CampShape.keyX(key);
                int z = CampShape.keyZ(key);
                boolean before = anchored(posts, panels, x - dx, z - dz);
                boolean after = anchored(posts, panels, x + dx, z + dz);
                if (!before && !after) {
                    loose.add(key);
                }
            }
            for (long key : loose) {
                panels.remove(key);
                wires.remove(key);
                changed = true;
            }
        }
    }

    private static boolean anchored(TreeSet<Long> posts, TreeSet<Long> panels, int x, int z) {
        long key = CampShape.key(x, z);
        return posts.contains(key) || panels.contains(key);
    }

    private static boolean towerBlocksPost(CampWatchtowerLayout tower, CampShape.Segment segment,
                                           int index, int last) {
        if (tower == null) {
            return false;
        }
        // Квадрат вышки занят её срубом: и наружный ряд с ногами, и ряд
        // вплотную к боку, куда заходит линия соседнего отрезка на ступени
        // обвода. Иначе соседний отрезок ставил бы в ногу опору с проволокой,
        // а вдоль бока вышки вырастал бы второй забор из панелей.
        if (tower.covers(segment.xAt(index), segment.zAt(index))) {
            return true;
        }
        if (!tower.segment().equals(segment)) {
            return false;
        }
        // Опора поперёк линии стены вплотную к ноге вышки — вторая нога: на
        // ступени обвода клетка соседнего отрезка оказывается рядом с её
        // крайней клеткой. Опору по линии стены не трогаем: она нужна панели,
        // которая начинается сразу за ногой, иначе та повисает без столба.
        int x = segment.xAt(index);
        int z = segment.zAt(index);
        boolean alongX = segment.side() == CampShape.Side.NORTH
                || segment.side() == CampShape.Side.SOUTH;
        for (int step = -1; step <= 1; step += 2) {
            int nx = alongX ? x : x + step;
            int nz = alongX ? z + step : z;
            if (tower.onWallCell(nx, nz)) {
                return true;
            }
        }
        return false;
    }

    public CampShape shape() {
        return this.shape;
    }

    /** Ворота или {@code null}, если на обводе нет отрезка под проём. */
    public Gate gate() {
        return this.gate;
    }

    /** Вышка или {@code null}; её квадрат зашивает шаблон, а не стена. */
    public CampWatchtowerLayout tower() {
        return this.tower;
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

    /** Сторона наружу для клетки стены; для клетки без опоры и панели — {@code null}. */
    public CampShape.Side sideOf(int x, int z) {
        return this.cellSides.get(CampShape.key(x, z));
    }

    public List<int[]> posts() {
        return unpack(this.posts);
    }

    /**
     * Опоры на поворотах обвода: первые и последние клетки отрезков.
     *
     * <p>Отрезки обвода стыкуются клеткой, поэтому конец одного отрезка и
     * начало следующего — одна и та же опора. Такая опора и есть угол двора:
     * на неё ставится наконечник вместо проволоки. Опоры внутри пролёта,
     * включая стойки ворот, в список не попадают.
     *
     * @return клетки угловых опор по возрастанию координат
     */
    public List<int[]> cornerPosts() {
        TreeSet<Long> corners = new TreeSet<>();
        for (CampShape.Segment segment : this.shape.segments()) {
            corners.add(cellKey(segment, 0));
            corners.add(cellKey(segment, segment.length() - 1));
        }
        corners.retainAll(this.posts);
        for (long key : this.posts) {
            if (isTurn(key)) {
                corners.add(key);
            }
        }
        return unpack(corners);
    }

    /**
     * Поворачивает ли линия стены на этой клетке.
     *
     * <p>Кроме концов отрезков поворот даёт и стык ступени: там опору ставит
     * {@code closeCornerSteps}, и она не является концом ни одного отрезка,
     * но стена на ней уходит в две перпендикулярные стороны. Без этого
     * признака на стыке стояла опора без оголовка — угол читался срезанным.
     */
    private boolean isTurn(long key) {
        int x = CampShape.keyX(key);
        int z = CampShape.keyZ(key);
        boolean alongX = wallAt(x - 1, z) || wallAt(x + 1, z);
        boolean alongZ = wallAt(x, z - 1) || wallAt(x, z + 1);
        return alongX && alongZ;
    }

    private boolean wallAt(int x, int z) {
        long key = CampShape.key(x, z);
        return this.posts.contains(key) || this.panels.contains(key);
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
