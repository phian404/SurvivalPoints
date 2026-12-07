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
                if (!candidate.fitsBody(shape) || candidate.hits(blocked)) {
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

    private boolean hits(Set<Long> blocked) {
        for (int i = 0; i < FOOTPRINT; i++) {
            for (int depth = 0; depth <= HALF; depth++) {
                int lx = this.segment.xAt(this.from + i) - this.segment.side().dx() * depth;
                int lz = this.segment.zAt(this.from + i) - this.segment.side().dz() * depth;
                if (blocked.contains(cellKey(lx, lz))) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean fitsBody(CampShape shape) {
        for (int i = 0; i < FOOTPRINT; i++) {
            for (int depth = 0; depth <= HALF; depth++) {
                int lx = this.segment.xAt(this.from + i) - this.segment.side().dx() * depth;
                int lz = this.segment.zAt(this.from + i) - this.segment.side().dz() * depth;
                if (!shape.contains(lx, lz)) {
                    return false;
                }
            }
        }
        return true;
    }
}
