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
     * Куда шагнуть, чтобы линия освободилась.
     *
     * <p>Проверяются только две точки — вбок от текущей позиции. Если свободна
     * ровно одна, шагаем туда; если обе или ни одна — не двигаемся: выбор
     * стороны по «меньшему числу перекрытий» раскачивал бы стража из стороны
     * в сторону, а при двух перекрытых сторонах короткий шаг всё равно не
     * поможет.
     *
     * @param to       точка прицеливания
     * @param leftEye  глаз стража после шага влево
     * @param rightEye глаз стража после шага вправо
     * @param blockers габариты союзников
     * @return сторона шага или {@link Side#NONE}
     */
    public static Side chooseSide(Point to, Point leftEye, Point rightEye, List<Box> blockers) {
        boolean leftClear = !blocked(leftEye, to, blockers);
        boolean rightClear = !blocked(rightEye, to, blockers);
        if (leftClear == rightClear) {
            return Side.NONE;
        }
        return leftClear ? Side.LEFT : Side.RIGHT;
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
