package com.phian404.survivalpoints.entity.rules;

import java.util.List;

/**
 * Линия огня стража и союзники на ней — чистое правило без мира.
 *
 * <p>Ванильный {@code hasLineOfSight} проверяет только блоки: союзник на линии
 * его не перекрывает, и страж стрелял сквозь своих. Здесь считается отдельно,
 * пересекает ли отрезок «глаз стража → цель» габарит союзника.
 *
 * <p>Класс не тянет {@code net.minecraft}: тесты гоняют его обычным JUnit.
 */
public final class GuardianLaneRules {

    private GuardianLaneRules() {
    }

    /** Точка в мире, блоки. */
    public record Point(double x, double y, double z) {
    }

    /** Габарит сущности — по осям мира, как {@code AABB}. */
    public record Box(double minX, double minY, double minZ,
                      double maxX, double maxY, double maxZ) {
    }

    /** С какой стороны от линии цели шагать. */
    public enum Side {
        LEFT, RIGHT, NONE
    }

    /**
     * Пересекает ли отрезок габарит.
     *
     * <p>Метод плит: для каждой оси находится отрезок параметра t, на котором
     * координата лежит внутри габарита; пересечение всех трёх даёт попадание.
     * Касание у самых концов (стрелок и цель) не считается перекрытием — иначе
     * цель, стоящая вплотную к союзнику, блокировала бы линию сама по себе.
     *
     * @param from глаз стрелка
     * @param to   точка прицеливания
     * @param box  габарит союзника
     * @return {@code true} — союзник стоит на линии огня
     */
    public static boolean intersects(Point from, Point to, Box box) {
        double tMin = 0.02D;
        double tMax = 0.98D;

        double[] start = {from.x(), from.y(), from.z()};
        double[] end = {to.x(), to.y(), to.z()};
        double[] low = {box.minX(), box.minY(), box.minZ()};
        double[] high = {box.maxX(), box.maxY(), box.maxZ()};

        for (int axis = 0; axis < 3; axis++) {
            double origin = start[axis];
            double delta = end[axis] - origin;

            if (Math.abs(delta) < 1.0E-9D) {
                if (origin < low[axis] || origin > high[axis]) {
                    return false;
                }
                continue;
            }

            double t1 = (low[axis] - origin) / delta;
            double t2 = (high[axis] - origin) / delta;
            if (t1 > t2) {
                double swap = t1;
                t1 = t2;
                t2 = swap;
            }
            tMin = Math.max(tMin, t1);
            tMax = Math.min(tMax, t2);
            if (tMin > tMax) {
                return false;
            }
        }
        return true;
    }

    /**
     * Есть ли хоть один союзник на линии огня.
     *
     * @param from     глаз стрелка
     * @param to       точка прицеливания
     * @param blockers габариты союзников
     * @return {@code true} — стрелять нельзя
     */
    public static boolean blocked(Point from, Point to, List<Box> blockers) {
        for (Box box : blockers) {
            if (intersects(from, to, box)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Пересекает ли габарит луч выстрела с запасом и продолжением за цель.
     *
     * <p>Отличие от {@link #intersects(Point, Point, Box)} — три поправки на
     * реальный выстрел:
     * <ul>
     *   <li>луч продолжается на {@code beyond} блоков <b>за</b> точку прицела:
     *       союзник, стоящий чуть позади цели, попадает под выстрел, а старая
     *       проверка обрывалась на цели и его не видела;</li>
     *   <li>габарит расширяется на {@code margin} блоков: пуля не точка, у
     *       TaCZ есть разброс и отдача, и «прошло в десяти сантиметрах» — это
     *       попадание в своего, а не чистая линия;</li>
     *   <li>точка прицела — та же, по которой стреляет оружие (глаз цели), а
     *       не пояс: проверяется тот луч, которым действительно стреляют.</li>
     * </ul>
     *
     * @param from   глаз стрелка
     * @param to     точка прицеливания (глаз цели)
     * @param beyond продолжение луча за цель, блоки
     * @param margin запас по толщине пули, блоки
     * @param box    габарит союзника
     * @return {@code true} — союзник под выстрелом
     */
    public static boolean intersectsAlong(Point from, Point to, Box box,
                                          double beyond, double margin) {
        double dx = to.x() - from.x();
        double dy = to.y() - from.y();
        double dz = to.z() - from.z();
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);

        Point end = to;
        if (length > 1.0E-6D && beyond > 0.0D) {
            end = new Point(to.x() + dx / length * beyond,
                    to.y() + dy / length * beyond,
                    to.z() + dz / length * beyond);
        }
        Box grown = new Box(box.minX() - margin, box.minY() - margin, box.minZ() - margin,
                box.maxX() + margin, box.maxY() + margin, box.maxZ() + margin);
        return intersects(from, end, grown);
    }

    /**
     * Есть ли союзник под выстрелом — с запасом и продолжением за цель.
     *
     * @param from     глаз стрелка
     * @param to       точка прицеливания (глаз цели)
     * @param beyond   продолжение луча за цель, блоки
     * @param margin   запас по толщине пули, блоки
     * @param blockers габариты союзников
     * @return {@code true} — стрелять нельзя
     */
    public static boolean blockedAlong(Point from, Point to, double beyond, double margin,
                                       List<Box> blockers) {
        for (Box box : blockers) {
            if (intersectsAlong(from, to, box, beyond, margin)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Куда шагнуть, чтобы линия освободилась.
     *
     * <p>Проверяются две точки — вбок от текущей позиции. Если свободна ровно
     * одна, шагаем туда. Если обе — страж всё равно шагает: линия из текущей
     * точки перекрыта, и именно это повод уйти. Сторону тогда выбирает
     * удаление от габаритов союзников: шагаем туда, где до них дальше, а при
     * равенстве — влево, чтобы страж не метался. Шага нет только когда
     * перекрыты обе стороны: короткий шаг там всё равно не поможет.
     *
     * @param to       точка прицеливания
     * @param leftEye  глаз стража после шага влево
     * @param rightEye глаз стража после шага вправо
     * @param blockers габариты союзников
     * @return сторона шага или {@link Side#NONE}
     */
    public static Side chooseSide(Point to, Point leftEye, Point rightEye, List<Box> blockers) {
        return chooseSide(to, leftEye, rightEye, blockers, 0.0D, 0.0D);
    }

    /**
     * Куда шагнуть, чтобы линия освободилась — по тому же лучу, что и выстрел.
     *
     * @param to       точка прицеливания
     * @param leftEye  глаз стража после шага влево
     * @param rightEye глаз стража после шага вправо
     * @param blockers габариты союзников
     * @param beyond   продолжение луча за цель, блоки
     * @param margin   запас по толщине пули, блоки
     * @return сторона шага или {@link Side#NONE}
     */
    public static Side chooseSide(Point to, Point leftEye, Point rightEye, List<Box> blockers,
                                  double beyond, double margin) {
        boolean leftClear = !blockedAlong(leftEye, to, beyond, margin, blockers);
        boolean rightClear = !blockedAlong(rightEye, to, beyond, margin, blockers);
        if (leftClear && rightClear) {
            // Обе стороны свободны — уходим от союзника, а не наугад:
            // сторона с большим удалением от габаритов стабильна и не заставит
            // стража шагать туда-сюда.
            return minDistanceSq(leftEye, blockers) >= minDistanceSq(rightEye, blockers)
                    ? Side.LEFT : Side.RIGHT;
        }
        if (!leftClear && !rightClear) {
            return Side.NONE;
        }
        return leftClear ? Side.LEFT : Side.RIGHT;
    }

    private static double minDistanceSq(Point point, List<Box> blockers) {
        double best = Double.MAX_VALUE;
        for (Box box : blockers) {
            double cx = (box.minX() + box.maxX()) * 0.5D;
            double cy = (box.minY() + box.maxY()) * 0.5D;
            double cz = (box.minZ() + box.maxZ()) * 0.5D;
            double dx = point.x() - cx;
            double dy = point.y() - cy;
            double dz = point.z() - cz;
            best = Math.min(best, dx * dx + dy * dy + dz * dz);
        }
        return best;
    }

    /**
     * Точка, смещённая вбок от направления на цель.
     *
     * @param fromX  X стража
     * @param fromZ  Z стража
     * @param toX    X цели
     * @param toZ    Z цели
     * @param offset величина смещения, блоки (положительная — вправо)
     * @return точка смещения в осях X/Z (Y = 0, её задаёт вызывающий)
     */
    public static Point sideways(double fromX, double fromZ, double toX, double toZ,
                                 double offset) {
        double dx = toX - fromX;
        double dz = toZ - fromZ;
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1.0E-6D) {
            return new Point(fromX, 0.0D, fromZ);
        }
        double rightX = -dz / length;
        double rightZ = dx / length;
        return new Point(fromX + rightX * offset, 0.0D, fromZ + rightZ * offset);
    }
}
