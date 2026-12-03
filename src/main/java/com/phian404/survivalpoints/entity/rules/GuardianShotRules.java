package com.phian404.survivalpoints.entity.rules;

/**
 * Баллистика арбалетного выстрела стража — чистое правило без мира и сущностей.
 *
 * <p>Повторяет расчёт из {@code BaseGuardianEntity.performRangedAttack}:
 * упреждение по скорости цели двумя проходами, компенсация гравитации и
 * смещение точки вылета от глаза к руке. Мир, звук и саму стрелу по-прежнему
 * создаёт сущность — здесь только числа.
 *
 * <p>Вектор свой, а не {@code Vec3}: правило проверяется обычными JUnit-тестами,
 * где классов Minecraft нет.
 */
public final class GuardianShotRules {

    /** Меньше этого горизонтального смещения считаем вырожденным. */
    private static final double DEGENERATE_SQR = 1.0E-6D;

    /** {@code Vec3.normalize()} ниже этой длины возвращает нулевой вектор. */
    private static final double ZERO_LENGTH = 1.0E-4D;

    private GuardianShotRules() {
    }

    /**
     * Трёхмерный вектор с нужными для выстрела операциями.
     *
     * @param x компонента X
     * @param y компонента Y
     * @param z компонента Z
     */
    public record Vector(double x, double y, double z) {

        /**
         * Квадрат длины — сравнения идут без корня.
         *
         * @return {@code x² + y² + z²}
         */
        public double lengthSqr() {
            return this.x * this.x + this.y * this.y + this.z * this.z;
        }

        /**
         * Длина вектора.
         *
         * @return корень из {@link #lengthSqr()}
         */
        public double length() {
            return Math.sqrt(this.lengthSqr());
        }

        /**
         * Единичный вектор; для почти нулевого — нулевой, как {@code Vec3}.
         *
         * @return нормализованная копия
         */
        public Vector normalize() {
            double length = this.length();
            if (length < ZERO_LENGTH) {
                return new Vector(0.0D, 0.0D, 0.0D);
            }
            return new Vector(this.x / length, this.y / length, this.z / length);
        }

        /**
         * Разность векторов.
         *
         * @param other вычитаемое
         * @return {@code this - other}
         */
        public Vector subtract(Vector other) {
            return new Vector(this.x - other.x, this.y - other.y, this.z - other.z);
        }

        /**
         * Сумма векторов.
         *
         * @param other слагаемое
         * @return {@code this + other}
         */
        public Vector add(Vector other) {
            return new Vector(this.x + other.x, this.y + other.y, this.z + other.z);
        }

        /**
         * Умножение на скаляр.
         *
         * @param factor множитель
         * @return растянутый вектор
         */
        public Vector scale(double factor) {
            return new Vector(this.x * factor, this.y * factor, this.z * factor);
        }

        /**
         * Горизонтальная часть вектора.
         *
         * @return вектор с обнулённой компонентой Y
         */
        public Vector flat() {
            return new Vector(this.x, 0.0D, this.z);
        }
    }

    /**
     * Готовое решение выстрела.
     *
     * @param aim         единичное направление полёта
     * @param spawn       точка появления стрелы
     * @param flightTicks время полёта, которым считались упреждение и сброс
     */
    public record Solution(Vector aim, Vector spawn, double flightTicks) {
    }

    /**
     * Горизонтальное направление на цель с запасным вариантом по взгляду.
     *
     * <p>Стрела вылетает не из головы, а из руки: смещение берётся по
     * направлению на цель, потому что курс тела разворачивается в конце тика.
     * Если цель стоит ровно над или под стражем, горизонтали нет — берём
     * горизонталь взгляда, а если и она нулевая, то фиксированное направление.
     *
     * @param eyeX    X глаза
     * @param eyeZ    Z глаза
     * @param targetX X цели
     * @param targetZ Z цели
     * @param lookX   X взгляда (запасной вариант)
     * @param lookZ   Z взгляда (запасной вариант)
     * @return единичное горизонтальное направление
     */
    public static Vector horizontalTowards(double eyeX, double eyeZ,
                                           double targetX, double targetZ,
                                           double lookX, double lookZ) {
        Vector toTarget = new Vector(targetX - eyeX, 0.0D, targetZ - eyeZ);
        if (toTarget.lengthSqr() < DEGENERATE_SQR) {
            toTarget = new Vector(lookX, 0.0D, lookZ);
            if (toTarget.lengthSqr() < DEGENERATE_SQR) {
                toTarget = new Vector(0.0D, 0.0D, 1.0D);
            }
        }
        return toTarget.normalize();
    }

    /**
     * Точка прицеливания с упреждением: два прохода по времени полёта.
     *
     * <p>Первый проход считает время до текущей позиции цели, второй уточняет
     * его по уже предсказанной точке. Без упреждения на 10+ блоках стрела уходит
     * в молоко и попадает в союзника за спиной цели.
     *
     * @param targetPos      позиция цели (ноги)
     * @param targetEyeY     высота глаз цели
     * @param targetVelocity скорость цели за тик
     * @param spawnBase      точка вылета у глаза
     * @param speed          скорость стрелы, блоков за тик
     * @param leadFactor     доля времени полёта, на которую целимся вперёд
     * @return точка прицеливания и время полёта
     */
    public static Solution lead(Vector targetPos, double targetEyeY, Vector targetVelocity,
                                Vector spawnBase, double speed, double leadFactor) {
        double flightTicks = spawnBase.subtract(targetPos).length() / speed;
        double leadScale = flightTicks * leadFactor;
        Vector aimPoint = new Vector(
                targetPos.x + targetVelocity.x * leadScale,
                targetEyeY + targetVelocity.y * leadScale,
                targetPos.z + targetVelocity.z * leadScale);

        flightTicks = spawnBase.subtract(aimPoint).length() / speed;
        leadScale = flightTicks * leadFactor;
        aimPoint = new Vector(
                targetPos.x + targetVelocity.x * leadScale,
                targetEyeY + targetVelocity.y * leadScale,
                targetPos.z + targetVelocity.z * leadScale);
        return new Solution(aimPoint, spawnBase, flightTicks);
    }

    /**
     * Полное решение: упреждение, компенсация гравитации и смещение вылета.
     *
     * @param eye            позиция глаза
     * @param targetPos      позиция цели (ноги)
     * @param targetEyeY     высота глаз цели
     * @param targetVelocity скорость цели за тик
     * @param fallbackDir    горизонталь взгляда на случай цели над головой
     * @param speed          скорость стрелы, блоков за тик
     * @param leadFactor     доля времени полёта для упреждения
     * @param gravity        ускорение свободного падения стрелы
     * @param spawnOffset    смещение базовой точки вылета вперёд от глаза
     * @param spawnForward   дополнительное смещение вперёд по направлению выстрела
     * @param spawnDown      смещение точки вылета вниз
     * @return направление, точка появления и время полёта
     */
    public static Solution solve(Vector eye, Vector targetPos, double targetEyeY,
                                 Vector targetVelocity, Vector fallbackDir,
                                 double speed, double leadFactor, double gravity,
                                 double spawnOffset, double spawnForward, double spawnDown) {
        Vector toTarget = horizontalTowards(eye.x, eye.z, targetPos.x, targetPos.z,
                fallbackDir.x, fallbackDir.z);
        Vector spawnBase = eye.add(toTarget.scale(spawnOffset));

        Solution lead = lead(targetPos, targetEyeY, targetVelocity, spawnBase, speed, leadFactor);

        // Компенсация гравитации: за время полёта стрела уходит вниз на 0.5*g*t².
        double drop = 0.5D * gravity * lead.flightTicks * lead.flightTicks;
        Vector aim = lead.aim.add(new Vector(0.0D, drop, 0.0D))
                .subtract(spawnBase).normalize();

        // Точка вылета: вперёд по направлению выстрела и чуть вниз, чтобы стрела
        // не возникала внутри модели. Направление и скорость не меняются.
        Vector aimFlat = aim.flat();
        if (aimFlat.lengthSqr() > DEGENERATE_SQR) {
            aimFlat = aimFlat.normalize();
        } else {
            aimFlat = toTarget;
        }
        Vector spawn = spawnBase.add(aimFlat.scale(spawnForward));
        spawn = new Vector(spawn.x, spawn.y - spawnDown, spawn.z);
        return new Solution(aim, spawn, lead.flightTicks);
    }
}
