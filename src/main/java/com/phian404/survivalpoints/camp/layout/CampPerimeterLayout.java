package com.phian404.survivalpoints.camp.layout;

import java.util.ArrayList;
import java.util.List;

/**
 * Раскладка клеток периметра лагеря в локальной сетке.
 *
 * <p>Только арифметика над индексами: ни блоков, ни уровня, ни состояния мира.
 * Поэтому раскладку можно проверять обычным JUnit-тестом, не поднимая сервер.
 *
 * <p>Локальная сетка — квадрат {@code 0..side} по обеим осям, где {@code side}
 * — сторона периметра в клетках. Север — {@code lz = 0}, юг —
 * {@code lz = side}; ворота стоят на южной стене.
 */
public final class CampPerimeterLayout {

    /** Шаг опор вдоль стены: каждая четвёртая клетка. */
    public static final int POST_STEP = 4;

    private CampPerimeterLayout() {
    }

    /** Клетка периметра, занятая опорой. */
    public static boolean isPostCell(int index) {
        return index % POST_STEP == 0;
    }

    /**
     * Клетка опоры у края проёма ворот.
     *
     * <p>Эти опоры выше остальной стены на блок и на ярусе 2 несут место под
     * верхний столб, поэтому проволока яруса 2 сюда не ставится.
     */
    public static boolean isGatePostCell(int index, int side) {
        int center = side / 2;
        return index == center - 2 || index == center + 2;
    }

    /**
     * Клетки южной стены внутри проёма ворот.
     *
     * <p>Готовые панели и проволока ярусов здесь не ставятся: крайние клетки
     * проёма получают сплошные панели на всех трёх ярусах, среднюю занимает
     * створка двери.
     */
    public static boolean isGateSpan(int index, int side) {
        int center = side / 2;
        return index >= center - 1 && index <= center + 1;
    }

    /**
     * Клетка коридора подхода к воротам.
     *
     * <p>Коридор идёт от ворот наружу: клетки проецируются на направление
     * ворот и на перпендикулярную ось, поэтому проверка не зависит от того,
     * куда смотрят ворота — направление задаётся шагом
     * {@code (faceStepX, faceStepZ)}, а боковая ось получается поворотом на
     * 90°: {@code (-faceStepZ, faceStepX)}.
     *
     * <p>Сама клетка ворот в коридор не входит ({@code forward == 0}), иначе
     * створка двери попала бы под срез головы подхода.
     *
     * @param gateX     координата ворот по X
     * @param gateZ     координата ворот по Z
     * @param faceStepX шаг направления ворот наружу по X (-1, 0 или 1)
     * @param faceStepZ шаг направления ворот наружу по Z (-1, 0 или 1)
     * @param halfWidth половина ширины коридора в клетках
     * @param margin    глубина коридора в клетках
     * @param x         проверяемая координата
     * @param z         проверяемая координата
     * @return {@code true}, если клетка входит в коридор
     */
    public static boolean isGateAccessCell(int gateX, int gateZ, int faceStepX, int faceStepZ,
                                           int halfWidth, int margin, int x, int z) {
        int forward = (x - gateX) * faceStepX + (z - gateZ) * faceStepZ;
        if (forward < 1 || forward > margin) {
            return false;
        }
        int sideways = Math.abs((x - gateX) * -faceStepZ + (z - gateZ) * faceStepX);
        return sideways <= halfWidth;
    }

    /**
     * Опоры северной и южной стен: от угла до угла включительно.
     *
     * <p>Углы ставятся один раз — обход этих стен идёт целиком, поэтому
     * западная и восточная используют {@link #innerPostIndices(int)}.
     */
    public static int[] outerPostIndices(int side) {
        int count = side / POST_STEP + 1;
        int[] indices = new int[count];
        for (int i = 0; i < count; i++) {
            indices[i] = i * POST_STEP;
        }
        return indices;
    }

    /** Опоры западной и восточной стен: только внутренние клетки, без углов. */
    public static int[] innerPostIndices(int side) {
        int count = Math.max(0, (side - 1) / POST_STEP);
        int[] indices = new int[count];
        for (int i = 0; i < count; i++) {
            indices[i] = (i + 1) * POST_STEP;
        }
        return indices;
    }

    /** Опоры по краям проёма ворот — их поднимают на четвёртый ярус. */
    public static int[] gatePostIndices(int side) {
        int center = side / 2;
        return new int[]{center - 2, center + 2};
    }

    /**
     * Клетки проёма, которые обшиваются глухими панелями на всех ярусах.
     *
     * <p>Средняя клетка проёма не входит: её занимает створка двери.
     */
    public static int[] gateBlindIndices(int side) {
        int center = side / 2;
        return new int[]{center - 1, center + 1};
    }

    /**
     * Весь проём ворот по порядку — под проволоку над перемычкой.
     *
     * <p>Проволока идёт через все три клетки: она замыкается на поднятые
     * опоры проёма, поэтому среднюю клетку пропускать нельзя.
     */
    public static int[] gateSpanIndices(int side) {
        int center = side / 2;
        return new int[]{center - 1, center, center + 1};
    }

    /** Стена периметра в локальной сетке. */
    public enum Wall {
        /** Северная стена, {@code z = 0}. */
        NORTH,
        /** Южная стена с воротами, {@code z = side}. */
        SOUTH,
        /** Западная стена, {@code x = 0}. */
        WEST,
        /** Восточная стена, {@code x = side}. */
        EAST
    }

    /**
     * Клетка, в которой ставится панель стены.
     *
     * <p>Панели занимают ярусы 0 и 1 и пропускают опоры: опора — отдельный
     * столб, панель поверх неё сломала бы венец стены. Южная стена
     * дополнительно пропускает проём ворот, а все стены — квадрат вышки:
     * там стоят её собственные стены.
     *
     * @param index клетка вдоль стены
     * @param side  сторона периметра в клетках
     * @param wall  стена
     * @param tower место вышки
     * @return {@code true}, если на этой клетке стоит панель
     */
    public static boolean isWallPanelCell(int index, int side, Wall wall, CampSpanLayout.Spans spans,
                                          CampWatchtowerLayout tower) {
        // Расстановка берётся с поправкой на вышку: опоры у её квадрата сняты,
        // их клетки остаются панельными — иначе на стене появилась бы дыра.
        if (spansForWall(spans, wall, tower).isPost(index)) {
            return false;
        }
        if (wall == Wall.SOUTH && isGateSpan(index, side)) {
            return false;
        }
        return !tower.onWall(wall, index);
    }

    /** Опоры стены по расстановке пролётов: углы и всё, что между ними. */
    public static int[] outerPostIndices(CampSpanLayout.Spans spans) {
        return spans.posts();
    }

    /**
     * Расстановка опор стены с поправкой на вышку.
     *
     * <p>Клетки своей стены вышка забирает под себя — опоры внутри её квадрата
     * не ставятся, их место занимают её угловые столбы. Убираются и опоры,
     * соседние с квадратом: нога вышки стоит на клетке {@code along±2}, и опора
     * пролёта в {@code along±3} встала бы с ней вплотную, читаясь как сдвоенный
     * столб. Клетка снятой опоры остаётся панельной, поэтому дыры в полотне
     * стены не появляется. Угловые опоры не снимаются никогда.
     *
     * @param spans расстановка пролётов стены
     * @param wall  стена
     * @param tower место вышки
     * @return расстановка без опор у квадрата вышки (или исходная)
     */
    public static CampSpanLayout.Spans spansForWall(CampSpanLayout.Spans spans, Wall wall,
                                                    CampWatchtowerLayout tower) {
        if (tower == null || tower.wall() != wall) {
            return spans;
        }
        int[] posts = spans.posts();
        List<Integer> kept = new ArrayList<>();
        for (int post : posts) {
            boolean corner = post == 0 || post == spans.side();
            if (!corner && (tower.onWall(wall, post - 1) || tower.onWall(wall, post + 1))) {
                continue;
            }
            kept.add(post);
        }
        if (kept.size() == posts.length) {
            return spans;
        }
        return new CampSpanLayout.Spans(spans.side(),
                kept.stream().mapToInt(Integer::intValue).toArray());
    }

    /** Опоры западной и восточной стен по расстановке: без углов. */
    public static int[] innerPostIndices(CampSpanLayout.Spans spans) {
        int[] all = spans.posts();
        int[] inner = new int[all.length - 2];
        System.arraycopy(all, 1, inner, 0, inner.length);
        return inner;
    }

    /**
     * Клетка, в которой идёт проволока второго яруса, по расстановке пролётов.
     *
     * <p>Отличие от {@link #isWallPanelCell(int, int, Wall, CampSpanLayout.Spans,
     * CampWatchtowerLayout)} только в южной стене: проволока идёт и над опорами
     * пролётов.
     */
    public static boolean isWallWireCell(int index, int side, Wall wall, CampSpanLayout.Spans spans,
                                         CampWatchtowerLayout tower) {
        if (wall == Wall.SOUTH && (isGateSpan(index, side) || isGatePostCell(index, side))) {
            return false;
        }
        return !tower.onWall(wall, index);
    }

    /** Панель стены при равномерном шаге опор — прежнее поведение. */
    public static boolean isWallPanelCell(int index, int side, Wall wall, CampWatchtowerLayout tower) {
        if (isPostCell(index)) {
            return false;
        }
        if (wall == Wall.SOUTH && isGateSpan(index, side)) {
            return false;
        }
        return !tower.onWall(wall, index);
    }

    /**
     * Клетка, в которой идёт проволока второго яруса.
     *
     * <p>У северной, западной и восточной стен проволока лежит на всех
     * клетках, включая опоры. Южная стена пропускает проём и его опоры:
     * опоры проёма подняты до яруса 3, и проволока заменила бы их верхний
     * блок, а над клетками проёма проволока идёт на ярусе 3.
     *
     * @param index клетка вдоль стены
     * @param side  сторона периметра в клетках
     * @param wall  стена
     * @param tower место вышки
     * @return {@code true}, если на этой клетке идёт проволока
     */
    public static boolean isWallWireCell(int index, int side, Wall wall, CampWatchtowerLayout tower) {
        if (wall == Wall.SOUTH && (isGateSpan(index, side) || isGatePostCell(index, side))) {
            return false;
        }
        return !tower.onWall(wall, index);
    }
}
