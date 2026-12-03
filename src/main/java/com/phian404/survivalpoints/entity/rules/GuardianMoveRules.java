package com.phian404.survivalpoints.entity.rules;

import com.phian404.survivalpoints.config.GuardianTuning;

/**
 * Движение стража — чистая арифметика скорости и курса без записи состояния.
 *
 * <p>Повторяет расчёт из {@code BaseGuardianEntity.moveDirectly},
 * {@code followPath} и {@code combatMoveSpeed}: сглаженный курс шага,
 * ограничение разворота, разгон/торможение и поправка скорости в стойке
 * оружия. Своё состояние (поля скорости и курса) по-прежнему ведёт сущность.
 *
 * <p>Класс не тянет {@code Mth}: правило проверяется обычными JUnit-тестами.
 */
public final class GuardianMoveRules {

    /** Ниже этой скорости считаем, что страж стоит. */
    private static final double REST_SPEED = 1.0E-4D;

    /** Минимальная базовая скорость, чтобы не делить на ноль. */
    private static final double MIN_ATTRIBUTE_SPEED = 0.01D;

    private GuardianMoveRules() {
    }

    /**
     * Курс шага для направления в мире.
     *
     * <p>Та же формула, что у ванильного взгляда: {@code yaw = atan2(-x, z)}.
     *
     * @param x компонента направления по X
     * @param z компонента направления по Z
     * @return курс в градусах
     */
    public static float yawForDirection(double x, double z) {
        return (float) Math.toDegrees(Math.atan2(-x, z));
    }

    /**
     * Ограниченный разворот курса шага за один тик.
     *
     * <p>В отличие от поворота тела здесь нет экспоненциального сглаживания:
     * шаг ограничен целиком углом {@link GuardianTuning#MOVE_TURN_SPEED_DEG},
     * поэтому страж не «заносится» на поворотах.
     *
     * @param current текущий курс, градусы
     * @param target  желаемый курс, градусы
     * @return курс после шага
     */
    public static float turnClamped(float current, float target) {
        float diff = GuardianFacingRules.wrapDegrees(target - current);
        float step = (float) Math.max(-GuardianTuning.MOVE_TURN_SPEED_DEG,
                Math.min(GuardianTuning.MOVE_TURN_SPEED_DEG, diff));
        return GuardianFacingRules.wrapDegrees(current + step);
    }

    /**
     * Компонента X единичного направления для курса шага.
     *
     * @param yaw курс в градусах
     * @return {@code -sin(yaw)}
     */
    public static double directionX(float yaw) {
        return -Math.sin(Math.toRadians(yaw));
    }

    /**
     * Компонента Z единичного направления для курса шага.
     *
     * @param yaw курс в градусах
     * @return {@code cos(yaw)}
     */
    public static double directionZ(float yaw) {
        return Math.cos(Math.toRadians(yaw));
    }

    /**
     * Скорость после разгона или торможения за один тик.
     *
     * <p>Со стоячего места первый тик даёт сразу целевую скорость: иначе
     * отходящий страж не успевает отойти от подошедшего вплотную врага.
     * На ходу скорость меняется не быстрее {@link GuardianTuning#MOVE_ACCELERATION}.
     *
     * @param current текущая горизонтальная скорость
     * @param target  целевая скорость (уже с поправкой на стойку)
     * @return скорость для этого тика
     */
    public static double approachSpeed(double current, double target) {
        double accel = current <= REST_SPEED ? target : GuardianTuning.MOVE_ACCELERATION;
        double diff = target - current;
        if (diff > accel) {
            diff = accel;
        } else if (diff < -accel) {
            diff = -accel;
        }
        return Math.max(0.0D, current + diff);
    }

    /**
     * Скорость с поправкой на стойку оружия.
     *
     * <p>Отход идёт по своему коэффициенту: с общим 0.30 страж пятился на
     * 0.075 блока за тик и не отрывался ни от кого, кто идёт быстрее.
     *
     * @param blocksPerTick запрошенная скорость
     * @param slowed        страж целится или перезаряжается
     * @param retreating    страж отходит
     * @return скорость для навигации и шага
     */
    public static double combatSpeed(double blocksPerTick, boolean slowed, boolean retreating) {
        if (!slowed) {
            return blocksPerTick;
        }
        double factor = retreating ? GuardianTuning.RETREAT_MOVE_FACTOR : GuardianTuning.AIM_MOVE_FACTOR;
        return blocksPerTick * factor;
    }

    /**
     * Вход движения (вбок, вперёд) для направления в мире при данном курсе.
     *
     * <p>Обратная к ванильному {@code moveRelative}: мир получается из входа как
     * {@code (x·cos − z·sin, z·cos + x·sin)}. Нужна, чтобы задать шаг в мировых
     * осях: курс тела в бою непрерывно доворачивается, и «шаг относительно курса»
     * закручивается дугой.
     *
     * @param worldX компонента направления по X
     * @param worldZ компонента направления по Z
     * @param yawDeg курс тела в градусах
     * @return {@code [вбок, вперёд]}
     */
    public static double[] inputForWorld(double worldX, double worldZ, float yawDeg) {
        double yaw = Math.toRadians(yawDeg);
        double sin = Math.sin(yaw);
        double cos = Math.cos(yaw);
        return new double[]{
                worldX * cos + worldZ * sin,
                worldZ * cos - worldX * sin
        };
    }

    /**
     * Модификатор скорости для ванильной навигации.
     *
     * <p>Она ждёт множитель от базовой скорости атрибута, а не блоки за тик.
     *
     * @param blocksPerTick  скорость в блоках за тик
     * @param attributeSpeed базовая скорость из атрибута
     * @return множитель для {@code navigateTo}
     */
    public static double navModifier(double blocksPerTick, double attributeSpeed) {
        return blocksPerTick / Math.max(MIN_ATTRIBUTE_SPEED, attributeSpeed);
    }
}
