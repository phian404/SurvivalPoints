package com.phian404.survivalpoints.camp.layout;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

/**
 * Место вышки в линии забора.
 *
 * <p>Вышка — квадрат {@value #FOOTPRINT}×{@value #FOOTPRINT} клеток, врезанный
 * в забор: её внешний ряд стоит вместо панелей пролёта, а тело уходит внутрь
 * двора. Поэтому место задаётся отрезком обвода и номером первой клетки на нём,
 * а не стеной квадрата: обвод стал ступенчатым, и «стена» больше не прямая.
 *
 * <p>Вышка всегда занимает пролёт целиком: раскладка стены ставит опоры на
 * краях её пяти клеток, так что между ними нет ни одной чужой панели.
 */
public final class CampWatchtowerLayout {

    /** Сторона квадрата вышки в клетках. */
    public static final int FOOTPRINT = 5;

    private static final int HALF = FOOTPRINT / 2;

    /** Короткий остаток отрезка под забор: столб, панель, столб. */
    private static final int MIN_STUB = 3;

    private final CampShape.Segment segment;
    private final int from;
    private final Set<Long> wallCells;

    private CampWatchtowerLayout(CampShape.Segment segment, int from) {
        this.segment = segment;
        this.from = from;
        Set<Long> cells = new HashSet<>(FOOTPRINT);
        for (int i = from; i < from + FOOTPRINT; i++) {
            cells.add(cellKey(segment.xAt(i), segment.zAt(i)));
        }
        this.wallCells = Set.copyOf(cells);
    }

    /**
     * Вышка на конкретном отрезке обвода.
     *
     * @param segment отрезок обвода
     * @param from    номер первой из пяти клеток отрезка
     * @return место вышки
     */
    public static CampWatchtowerLayout at(CampShape.Segment segment, int from) {
        Objects.requireNonNull(segment, "segment");
        if (from < 0 || from + FOOTPRINT > segment.length()) {
            throw new IllegalArgumentException("вышке не хватает места на отрезке "
                    + segment.from() + ".." + segment.to() + " с клетки " + from);
        }
        return new CampWatchtowerLayout(segment, from);
    }

    /**
     * Вышка в готовом кармане двора.
     *
     * <p>Карман {@link CampModuleGrid#pocketRect} — квадрат ровно по габариту
     * вышки, поэтому его наружная грань становится отрезком обвода длины
     * {@value #FOOTPRINT}. Такой отрезок и есть готовое место: вышка встаёт в
     * карман целиком, без перебора и без {@code Random}. Перебор остаётся
     * запасным путём для старых лагерей, где кармана нет.
     *
     * @param shape форма двора
     * @param side  сторона, с которой вырезан карман
     * @return место в кармане или {@code null}, если кармана нет
     */
    public static CampWatchtowerLayout pocket(CampShape shape, CampShape.Side side) {
        if (side == null) {
            return null;
        }
        for (CampShape.Segment segment : shape.segments()) {
            if (segment.side() != side || segment.length() != FOOTPRINT) {
                continue;
            }
            CampWatchtowerLayout candidate = new CampWatchtowerLayout(segment, 0);
            if (candidate.fitsBody(shape) && candidate.onOuterEdge(shape)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Выступает ли ряд вышки из стены.
     *
     * <p>Отрезок в пять клеток бывает и просто участком длинной стены: тогда
     * вышка встала бы в глубине двора, а не в кармане. Карман узнаётся по
     * тому, что его ряд — самый дальний в этих строках, а соседние строки
     * уже: снаружи за ним уже ничего нет.
     */
    private boolean onOuterEdge(CampShape shape) {
        boolean east = this.segment.side() == CampShape.Side.EAST;
        int wall = this.segment.fixed();
        int from = centerZ() - HALF;
        int to = centerZ() + HALF;
        for (int z = from; z <= to; z++) {
            if (edgeAt(shape, z, east) != wall) {
                return false;
            }
        }
        return narrower(shape, from - 1, east, wall) && narrower(shape, to + 1, east, wall);
    }

    /** Строка уже ряда вышки: пустая строка считается уже. */
    private static boolean narrower(CampShape shape, int z, boolean east, int wall) {
        int edge = edgeAt(shape, z, east);
        if (edge == (east ? Integer.MIN_VALUE : Integer.MAX_VALUE)) {
            return true;
        }
        return east ? edge < wall : edge > wall;
    }

    /** Крайняя клетка двора в строке: восточная или западная. */
    private static int edgeAt(CampShape shape, int z, boolean east) {
        int edge = east ? Integer.MIN_VALUE : Integer.MAX_VALUE;
        for (int x = shape.minX(); x <= shape.maxX(); x++) {
            if (!shape.contains(x, z)) {
                continue;
            }
            edge = east ? Math.max(edge, x) : Math.min(edge, x);
        }
        return edge;
    }

    /**
     * Выбрать место вышке на обводе двора.
     *
     * <p>Отсекаются места, где пяти клеткам мешают занятые клетки (модули,
     * костёр, рама ворот) или где тело вышки выходит за двор. Предпочтение —
     * местам, не упирающимся в конец отрезка: на повороте или ступени обвода
     * вышка закрыла бы собой угол.
     *
     * @param shape   форма двора
     * @param blocked занятые клетки в координатах двора
     * @param seed    сид лагеря
     * @return выбранное место
     */
    public static CampWatchtowerLayout choose(CampShape shape, Set<Long> blocked, long seed) {
        return choose(shape, blocked, seed, null);
    }

    /**
     * Место вышки с предпочтительной гранью обвода.
     *
     * <p>Карман под вышку {@link CampModuleGrid#courtyard} вырезает в одном
     * угле двора, поэтому вышка обязана встать на эту грань: иначе её ноги и
     * лестница окажутся там, где стоит плац палаток. Если на этой грани места
     * нет (тесный старый двор), выбор идёт по всему обводу.
     *
     * @param preferred грань с карманом или {@code null}
     */
    public static CampWatchtowerLayout choose(CampShape shape, Set<Long> blocked, long seed,
                                              CampShape.Side preferred) {
        List<CampWatchtowerLayout> pool = stage(shape, blocked, preferred);
        if (pool.isEmpty()) {
            pool = stage(shape, blocked, null);
        }
        if (pool.isEmpty()) {
            throw new IllegalStateException("на обводе двора нет места вышке");
        }
        return pool.get(new Random(seed).nextInt(pool.size()));
    }

    /**
     * Грань вышки с постепенным ослаблением требований.
     *
     * <p>Сначала ищется место с чистым остатком и без чужих линий забора
     * в теле, потом без линии в теле, потом любое. Ослабевать нужно внутри
     * одной грани: иначе при строгих требованиях пул пуст на грани с карманом,
     * и вышка уезжает на чужую грань, где забор идёт вдоль неё.
     */
    private static List<CampWatchtowerLayout> stage(CampShape shape, Set<Long> blocked,
                                                    CampShape.Side side) {
        List<CampWatchtowerLayout> pool = pool(shape, blocked, side, true, true);
        if (pool.isEmpty()) {
            pool = pool(shape, blocked, side, true, false);
        }
        if (pool.isEmpty()) {
            pool = pool(shape, blocked, side, false, false);
        }
        return pool;
    }

    /**
     * Не проходит ли линия забора сквозь тело вышки.
     *
     * <p>Квадрат вышки, поставленный вплотную к соседнему отрезку обвода,
     * перекрывает его линией забора: столбы и панели чужой стены оказываются
     * внутри вышки. Поэтому места, где чужая линия забора заходит внутрь тела,
     * отсекаются. Вплотную к боку вышки забор вставать может: план обходит
     * клетки вышки, а не соседние с ними, и карман под вышку как раз упирается
     * в тело с обеих сторон.
     */
    private boolean freeOfWallLines(CampShape shape) {
        for (CampShape.Segment segment : shape.segments()) {
            for (int i = 0; i < segment.length(); i++) {
                int lx = segment.xAt(i);
                int lz = segment.zAt(i);
                if (!covers(lx, lz) || this.wallCells.contains(cellKey(lx, lz))) {
                    continue;
                }
                return false;
            }
        }
        return true;
    }

    /**
     * Годится ли остаток отрезка до вышки и после неё под забор.
     *
     * <p>Остаток в одну клетку — это огрызок: опору рядом с ногой вышки план
     * снимает, и от огрызка остаётся одна панель без столбов, висящая в
     * воздухе. Поэтому такой остаток считается только в последнюю очередь,
     * когда других мест на обводе нет.
     */
    private boolean stubIsClean() {
        int before = this.from;
        int after = this.segment.length() - this.from - FOOTPRINT;
        return (before == 0 || before >= MIN_STUB) && (after == 0 || after >= MIN_STUB);
    }

    private static List<CampWatchtowerLayout> pool(CampShape shape, Set<Long> blocked,
                                                   CampShape.Side only, boolean cleanStub,
                                                   boolean clearSides) {
        List<CampWatchtowerLayout> free = new ArrayList<>();
        List<CampWatchtowerLayout> edges = new ArrayList<>();
        for (CampShape.Segment segment : shape.segments()) {
            if (only != null && segment.side() != only) {
                continue;
            }
            for (int from = 0; from + FOOTPRINT <= segment.length(); from++) {
                CampWatchtowerLayout candidate = new CampWatchtowerLayout(segment, from);
                if (!candidate.fitsBody(shape) || candidate.overlaps(blocked)) {
                    continue;
                }
                if (cleanStub && !candidate.stubIsClean()) {
                    continue;
                }
                if (clearSides && !candidate.freeOfWallLines(shape)) {
                    continue;
                }
                if (candidate.touchesEnd()) {
                    edges.add(candidate);
                } else {
                    free.add(candidate);
                }
            }
        }
        return free.isEmpty() ? edges : free;
    }

    /** Ключ клетки в координатах двора. */
    public static long cellKey(int lx, int lz) {
        return ((long) lx << 32) | (lz & 0xffffffffL);
    }

    public CampShape.Segment segment() {
        return this.segment;
    }

    /** Наружу смотрит эта грань обвода. */
    public CampShape.Side side() {
        return this.segment.side();
    }

    /** Номер первой клетки вышки на отрезке. */
    public int from() {
        return this.from;
    }

    /** Центральная клетка вышки на отрезке. */
    public int centerIndex() {
        return this.from + HALF;
    }

    /** Центр вышки по X: наружный ряд плюс половина тела внутрь. */
    public int centerX() {
        return this.segment.xAt(centerIndex()) - this.segment.side().dx() * HALF;
    }

    /** Центр вышки по Z. */
    public int centerZ() {
        return this.segment.zAt(centerIndex()) - this.segment.side().dz() * HALF;
    }

    /** Клетка наружного ряда вышки: {@code offset} от центральной клетки. */
    public int wallX(int offset) {
        return this.segment.xAt(centerIndex() + offset);
    }

    /** Клетка наружного ряда вышки по Z. */
    public int wallZ(int offset) {
        return this.segment.zAt(centerIndex() + offset);
    }

    /** Попадает ли клетка внутрь квадрата вышки. */
    public boolean covers(int lx, int lz) {
        int dx = Math.abs(lx - centerX());
        int dz = Math.abs(lz - centerZ());
        return dx <= HALF && dz <= HALF;
    }

    /** Стоит ли клетка отрезка в наружном ряду вышки. */
    public boolean onWall(CampShape.Segment other, int index) {
        return this.wallCells.contains(cellKey(other.xAt(index), other.zAt(index)));
    }

    /** Занимает ли клетка наружный ряд вышки. */
    public boolean onWallCell(int lx, int lz) {
        return this.wallCells.contains(cellKey(lx, lz));
    }

    private boolean touchesEnd() {
        return this.from == 0 || this.from + FOOTPRINT == this.segment.length();
    }

    /**
     * Задевает ли тело вышки занятые клетки.
     *
     * <p>Проверяется весь квадрат, а не три ряда в глубину: шаблон вышки
     * занимает пять клеток во все стороны, и его внутренние два ряда раньше
     * не проверялись вовсе — вышка могла лечь на резерв костра или на плац
     * палаток, и валидация этого не видела.
     *
     * @param blocked занятые клетки в координатах двора
     * @return {@code true}, если хоть одна клетка квадрата занята
     */
    public boolean overlaps(Set<Long> blocked) {
        for (int dz = -HALF; dz <= HALF; dz++) {
            for (int dx = -HALF; dx <= HALF; dx++) {
                if (blocked.contains(cellKey(centerX() + dx, centerZ() + dz))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Входит ли тело вышки во двор целиком.
     *
     * <p>Тот же квадрат {@value #FOOTPRINT}×{@value #FOOTPRINT}, что и в
     * {@link #covers}: габарит у постановки, у проверки и у шаблона один.
     */
    private boolean fitsBody(CampShape shape) {
        for (int dz = -HALF; dz <= HALF; dz++) {
            for (int dx = -HALF; dx <= HALF; dx++) {
                if (!shape.contains(centerX() + dx, centerZ() + dz)) {
                    return false;
                }
            }
        }
        return true;
    }
}
