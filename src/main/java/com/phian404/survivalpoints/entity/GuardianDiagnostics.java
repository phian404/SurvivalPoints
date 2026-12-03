package com.phian404.survivalpoints.entity;

import com.phian404.survivalpoints.config.GuardianTuning;
import com.phian404.survivalpoints.debug.GuardianTrace;
import com.phian404.survivalpoints.debug.PerfDiagnostics;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;

/**
 * Диагностическое состояние стража: след движения, счётчики боя и замеры
 * аномалий (зависание, подскок, отбрасывание, «невидимый полублок»).
 *
 * <p>Вынесено из {@link BaseGuardianEntity}, чтобы сущность занималась
 * поведением, а диагностика жила отдельно. Ни одно поле этого класса не
 * сохраняется в NBT и не влияет на игровую логику: счётчики читают готовые
 * значения, остальное пишет только {@code GuardianHangDetector} и команды
 * отладки.
 *
 * <p>Экземпляр принадлежит сущности (не статика): состояние у каждого стража
 * своё, а сама сущность остаётся единственным источником правды.
 */
public final class GuardianDiagnostics {

    // ==================== Зависание в воздухе ====================

    /** Сколько тиков страж находится в воздухе, не падая. */
    private int airborneTicks = 0;

    /** Отчёт о зависании уже отправлен — чтобы не спамить. */
    private boolean hangReported = false;

    // ==================== Подскоки и погружение ====================

    /** Был ли страж в воздухе в прошлом тике. */
    private boolean wasAirborne = false;

    /** Операция MoveControl в момент отрыва от земли. */
    private String takeoffOperation = "";

    /** Тик последнего приземления после полёта. */
    private int lastLandingTick = -1000;

    /** Сколько приземлений подряд в текущем окне. */
    private int bounceCount = 0;

    /** Серия подскоков уже отчиталась. */
    private boolean bounceReported = false;

    /** Сколько тиков страж непрерывно погружается в воду. */
    private int sinkingTicks = 0;

    /** Погружение уже отчиталось — не спамим лог. */
    private boolean sinkingReported = false;

    // ==================== «Невидимый полублок» ====================

    /** Значение onGround в прошлом тике — чтобы заметить переключение. */
    private boolean prevGroundedDiag = true;

    /** y в момент последнего переключения onGround. */
    private double lastGroundToggleY = 0.0D;

    /** Тик последнего переключения onGround. */
    private int lastGroundToggleTick = -1000;

    /** Сколько переключений onGround в текущей серии. */
    private int floatHangCount = 0;

    /** Максимальное отклонение по высоте за текущую воздушную фазу. */
    private double airborneYSpan = 0.0D;

    /** Серия «невидимого полублока» уже отчиталась. */
    private boolean floatHangReported = false;

    // ==================== Отбрасывание ====================

    /** Тиков подряд у вершины дуги (|vy| мала, но страж в воздухе и высоко). */
    private int knockbackHangTicks = 0;

    /** Максимальная высота текущей воздушной фазы. */
    private double airPhaseMaxY = 0.0D;

    /** Высота, с которой началась текущая воздушная фаза. */
    private double airPhaseStartY = 0.0D;

    /** Фаза «отбрасывание» уже отчиталась. */
    private boolean knockbackReported = false;

    // ==================== След движения ====================

    private final double[] trailY = new double[GuardianTuning.MOTION_TRAIL_TICKS];
    private final double[] trailVy = new double[GuardianTuning.MOTION_TRAIL_TICKS];
    private final float[] trailZza = new float[GuardianTuning.MOTION_TRAIL_TICKS];
    private final float[] trailXxa = new float[GuardianTuning.MOTION_TRAIL_TICKS];
    private final boolean[] trailGrounded = new boolean[GuardianTuning.MOTION_TRAIL_TICKS];
    private final boolean[] trailJumping = new boolean[GuardianTuning.MOTION_TRAIL_TICKS];
    private final int[] trailOp = new int[GuardianTuning.MOTION_TRAIL_TICKS];
    private final int[] trailStun = new int[GuardianTuning.MOTION_TRAIL_TICKS];
    private final boolean[] trailHcoll = new boolean[GuardianTuning.MOTION_TRAIL_TICKS];

    /** Куда писать следующий снимок. */
    private int trailHead = 0;

    /** Сколько снимков накоплено (до {@link GuardianTuning#MOTION_TRAIL_TICKS}). */
    private int trailSize = 0;

    // ==================== Источник прыжка ====================

    /** Кто последний выставил {@code jumping = true} (класс.метод из стека). */
    private String jumpSource = "";

    /** Сколько раз за жизнь страж отрывался от земли. */
    private int jumpCount = 0;

    /** Тик последнего отрыва. */
    private int lastJumpTick = -1000;

    /** Сколько тиков подряд {@code jumping} остаётся true. */
    private int jumpingStreak = 0;

    /** Серия «jumping не снимается» уже отчиталась. */
    private boolean jumpingStreakReported = false;

    /** Тик последней записи «сброс навигации» — ограничитель частоты. */
    private int lastNavResetLogTick = -1000;

    /** Ограничитель частоты записи источника прыжка. */
    private int jumpSourceCooldown = 0;

    // ==================== Счётчики ====================

    /** Сколько стрел выстрелено. */
    private int shotsFired = 0;

    /** Сколько попаданий зарегистрировал сервер. */
    private int arrowsHit = 0;

    /** Сколько урона суммарно нанесено. */
    private float damageDealt = 0.0F;

    /** Тик последнего полученного урона — для замера сдвига после удара. */
    private int lastHurtTick = -1;
    private double lastHurtX = 0.0D;
    private double lastHurtZ = 0.0D;

    /** Сколько раз страж махнул мечом. */
    private int meleeSwingCount = 0;

    /** Сколько раз удар мечом был засчитан. */
    private int meleeHitCount = 0;

    public GuardianDiagnostics() {
    }

    // ==================== Доступ для GuardianHangDetector ====================

    /** Операция MoveControl в момент отрыва от земли — для диагностики подскоков. */
    public String getTakeoffOperation() {
        return this.takeoffOperation;
    }

    public void setTakeoffOperation(String operation) {
        this.takeoffOperation = operation;
    }

    public boolean isWasAirborne() {
        return this.wasAirborne;
    }

    public void setWasAirborne(boolean value) {
        this.wasAirborne = value;
    }

    public int getLastLandingTick() {
        return this.lastLandingTick;
    }

    public void setLastLandingTick(int tick) {
        this.lastLandingTick = tick;
    }

    public int getBounceCount() {
        return this.bounceCount;
    }

    public void setBounceCount(int count) {
        this.bounceCount = count;
    }

    public boolean isBounceReported() {
        return this.bounceReported;
    }

    public void setBounceReported(boolean reported) {
        this.bounceReported = reported;
    }

    public int getSinkingTicks() {
        return this.sinkingTicks;
    }

    public void setSinkingTicks(int ticks) {
        this.sinkingTicks = ticks;
    }

    public boolean isSinkingReported() {
        return this.sinkingReported;
    }

    public void setSinkingReported(boolean reported) {
        this.sinkingReported = reported;
    }

    /** Отчёт о зависании уже был отправлен. */
    public boolean isHangReported() {
        return this.hangReported;
    }

    public void setHangReported(boolean reported) {
        this.hangReported = reported;
    }

    /** Тиков подряд у вершины дуги отбрасывания. */
    public int getKnockbackHangTicks() {
        return this.knockbackHangTicks;
    }

    public void setKnockbackHangTicks(int ticks) {
        this.knockbackHangTicks = ticks;
    }

    /** Максимальная высота текущей воздушной фазы. */
    public double getAirPhaseMaxY() {
        return this.airPhaseMaxY;
    }

    public void setAirPhaseMaxY(double value) {
        this.airPhaseMaxY = value;
    }

    /** Высота, с которой началась текущая воздушная фаза. */
    public double getAirPhaseStartY() {
        return this.airPhaseStartY;
    }

    public void setAirPhaseStartY(double value) {
        this.airPhaseStartY = value;
    }

    /** Фаза «отбрасывание» уже отчиталась. */
    public boolean isKnockbackReported() {
        return this.knockbackReported;
    }

    public void setKnockbackReported(boolean reported) {
        this.knockbackReported = reported;
    }

    // ==================== Замеры M1–M5 ====================

    /** Сколько тиков страж в воздухе и не падает. */
    public int getAirborneTicks() {
        return this.airborneTicks;
    }

    public void setAirborneTicks(int ticks) {
        this.airborneTicks = ticks;
    }

    /** Значение onGround в прошлом тике (для поиска переключений). */
    public boolean isPrevGroundedDiag() {
        return this.prevGroundedDiag;
    }

    public void setPrevGroundedDiag(boolean value) {
        this.prevGroundedDiag = value;
    }

    /** y в момент последнего переключения onGround. */
    public double getLastGroundToggleY() {
        return this.lastGroundToggleY;
    }

    public void setLastGroundToggleY(double value) {
        this.lastGroundToggleY = value;
    }

    /** Тик последнего переключения onGround. */
    public int getLastGroundToggleTick() {
        return this.lastGroundToggleTick;
    }

    public void setLastGroundToggleTick(int tick) {
        this.lastGroundToggleTick = tick;
    }

    /** Сколько переключений onGround в текущей серии. */
    public int getFloatHangCount() {
        return this.floatHangCount;
    }

    public void setFloatHangCount(int count) {
        this.floatHangCount = count;
    }

    /** Наибольшее отклонение по высоте за текущую воздушную фазу. */
    public double getAirborneYSpan() {
        return this.airborneYSpan;
    }

    public void setAirborneYSpan(double value) {
        this.airborneYSpan = value;
    }

    /** Серия «невидимого полублока» уже отчиталась. */
    public boolean isFloatHangReported() {
        return this.floatHangReported;
    }

    public void setFloatHangReported(boolean reported) {
        this.floatHangReported = reported;
    }

    // ==================== След движения ====================

    /**
     * Снимок тика для замера M1 — БЕЗ аллокаций.
     *
     * <p>Копится каждый тик, но никуда не пишется, пока не сработает детектор.
     */
    public void pushMotionTrail(boolean grounded, double y, double vy,
                                float zza, float xxa, boolean jumping, int opOrdinal,
                                int stunTicks, boolean horizontalCollision) {
        this.trailY[this.trailHead] = y;
        this.trailVy[this.trailHead] = vy;
        this.trailZza[this.trailHead] = zza;
        this.trailXxa[this.trailHead] = xxa;
        this.trailGrounded[this.trailHead] = grounded;
        this.trailJumping[this.trailHead] = jumping;
        this.trailOp[this.trailHead] = opOrdinal;
        this.trailStun[this.trailHead] = stunTicks;
        this.trailHcoll[this.trailHead] = horizontalCollision;
        this.trailHead = (this.trailHead + 1) % GuardianTuning.MOTION_TRAIL_TICKS;
        if (this.trailSize < GuardianTuning.MOTION_TRAIL_TICKS) {
            this.trailSize++;
        }
    }

    /** Есть ли накопленный след движения. */
    public boolean hasMotionTrail() {
        return this.trailSize > 0;
    }

    /**
     * След движения одной строкой — от самого старого снимка к самому свежему.
     *
     * <p>Формат: {@code y/vy/g/j/zza/xxa/op/stun/hColl}. Строка собирается
     * только в момент отчёта, поэтому её стоимость не важна.
     */
    public String describeMotionTrail() {
        if (this.trailSize == 0) {
            return "-";
        }
        StringBuilder sb = new StringBuilder();
        int start = (this.trailHead - this.trailSize + GuardianTuning.MOTION_TRAIL_TICKS)
                % GuardianTuning.MOTION_TRAIL_TICKS;
        for (int i = 0; i < this.trailSize; i++) {
            int idx = (start + i) % GuardianTuning.MOTION_TRAIL_TICKS;
            if (i > 0) {
                sb.append(" ; ");
            }
            sb.append(GuardianSnapshot.fmt(this.trailY[idx], 2))
                    .append('/').append(GuardianSnapshot.fmt(this.trailVy[idx], 3))
                    .append('/').append(this.trailGrounded[idx] ? "G" : "a")
                    .append('/').append(this.trailJumping[idx] ? "J" : "-")
                    .append('/').append(GuardianSnapshot.fmt(this.trailZza[idx], 2))
                    .append('/').append(GuardianSnapshot.fmt(this.trailXxa[idx], 2))
                    .append('/').append(GuardianMoveControl.operationName(this.trailOp[idx]))
                    .append("/stun=").append(this.trailStun[idx])
                    .append("/hColl=").append(this.trailHcoll[idx] ? "1" : "0");
        }
        return sb.toString();
    }

    /** Очистить след движения после отчёта. */
    public void clearMotionTrail() {
        this.trailSize = 0;
        this.trailHead = 0;
    }

    // ==================== Источник прыжка ====================

    /** Кто последний выставил {@code jumping = true}. */
    public String getJumpSource() {
        return this.jumpSource;
    }

    public void setJumpSource(String source) {
        this.jumpSource = source;
    }

    /** Сколько раз страж отрывался от земли. */
    public int getJumpCount() {
        return this.jumpCount;
    }

    public void setJumpCount(int count) {
        this.jumpCount = count;
    }

    /** Тик последнего отрыва от земли. */
    public int getLastJumpTick() {
        return this.lastJumpTick;
    }

    public void setLastJumpTick(int tick) {
        this.lastJumpTick = tick;
    }

    /** Сколько тиков подряд {@code jumping} остаётся true. */
    public int getJumpingStreak() {
        return this.jumpingStreak;
    }

    public void setJumpingStreak(int ticks) {
        this.jumpingStreak = ticks;
    }

    /** Серия «jumping не снимается» уже отчиталась. */
    public boolean isJumpingStreakReported() {
        return this.jumpingStreakReported;
    }

    public void setJumpingStreakReported(boolean reported) {
        this.jumpingStreakReported = reported;
    }

    /** Прошёл ли ограничитель частоты записи «сброс навигации». */
    public boolean shouldLogNavReset(int tickCount) {
        return tickCount - this.lastNavResetLogTick >= GuardianTuning.NAV_RESET_LOG_COOLDOWN;
    }

    public void markNavResetLogged(int tickCount) {
        this.lastNavResetLogTick = tickCount;
    }

    /** Прошёл ли ограничитель частоты записи источника прыжка. */
    public boolean consumeJumpSourceCooldown() {
        if (this.jumpSourceCooldown > 0) {
            return false;
        }
        this.jumpSourceCooldown = GuardianTuning.JUMP_SOURCE_LOG_COOLDOWN;
        return true;
    }

    /** Тик кулдаунов диагностики (источник прыжка). */
    public void tickCooldowns() {
        if (this.jumpSourceCooldown > 0) {
            this.jumpSourceCooldown--;
        }
    }

    /**
     * Определяет, кто вызвал {@code setJumping(boolean)} — по стеку.
     *
     * <p>Идём по стеку вверх и берём первый кадр вне иерархии сущностей: так
     * в логе появляется либо ванильный {@code FloatGoal}, либо
     * {@code MoveControl}, либо наш собственный код.
     */
    public static String resolveJumpSource() {
        StackTraceElement[] frames = Thread.currentThread().getStackTrace();
        for (StackTraceElement frame : frames) {
            String cls = frame.getClassName();
            if (cls.equals(BaseGuardianEntity.class.getName())
                    || cls.equals(Thread.class.getName())
                    || cls.equals("net.minecraft.world.entity.Entity")
                    || cls.equals("net.minecraft.world.entity.LivingEntity")
                    || cls.equals("net.minecraft.world.entity.Mob")
                    || cls.equals("net.minecraft.world.entity.PathfinderMob")) {
                continue;
            }
            String simple = cls.substring(cls.lastIndexOf('.') + 1);
            return simple + "." + frame.getMethodName();
        }
        return "неизвестно";
    }

    /**
     * Кто вызвал сброс маршрута — по стеку.
     *
     * <p>Возвращает ближайший кадр вне класса стража: по нему видно, какой гол
     * или какое состояние сбрасывает маршрут.
     */
    public static String resolveNavResetCaller() {
        StackTraceElement[] frames = Thread.currentThread().getStackTrace();
        String self = BaseGuardianEntity.class.getName();
        for (StackTraceElement frame : frames) {
            String cls = frame.getClassName();
            if (cls.equals(self) || cls.equals(Thread.class.getName())) {
                continue;
            }
            String simple = cls.substring(cls.lastIndexOf('.') + 1);
            return simple + "." + frame.getMethodName();
        }
        return "неизвестно";
    }

    // ==================== Замеры M7/M8 ====================

    /**
     * Блок под ногами стража в виде {@code minecraft:id}.
     *
     * <p>Нужен замеру M1: если {@code onGround() == true}, а под ногами воздух —
     * это и есть «невидимый полублок» из описания владельца.
     */
    public String getBlockBelowName(BaseGuardianEntity guard) {
        BlockPos below = BlockPos.containing(guard.getX(), guard.getY() - 0.2D, guard.getZ());
        return guard.level().getBlockState(below).getBlock()
                .builtInRegistryHolder().key().location().toString();
    }

    /** Высота над блоком под ногами (дробная часть координаты y). */
    public double getHeightAboveBlock(BaseGuardianEntity guard) {
        return guard.getY() - Math.floor(guard.getY());
    }

    /**
     * Конечный узел текущего маршрута — замер M7.
     *
     * <p>Формат: {@code x/z@расстояние(узлов,пройдено)}, либо {@code -}.
     */
    public String describePathEnd(BaseGuardianEntity guard) {
        Path path = guard.getNavigation().getPath();
        if (path == null) {
            return "-";
        }
        Node end = path.getEndNode();
        if (end == null) {
            return "-";
        }
        double dx = end.x + 0.5D - guard.getX();
        double dz = end.z + 0.5D - guard.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        return GuardianSnapshot.fmt(end.x + 0.5D, 1) + "/" + GuardianSnapshot.fmt(end.z + 0.5D, 1)
                + "@" + GuardianSnapshot.fmt(dist, 2)
                + "(узлов=" + path.getNodeCount()
                + ",пройдено=" + path.getNextNodeIndex() + ")";
    }

    /** Достигнут ли последний узел маршрута (маршрут построен, но исчерпан). */
    public boolean isPathExhausted(BaseGuardianEntity guard) {
        Path path = guard.getNavigation().getPath();
        return path != null && path.getNextNodeIndex() >= path.getNodeCount() - 1;
    }

    /**
     * Сырое состояние текущего маршрута: достижимость, остаток, узлы.
     *
     * <p>{@code canReach} — ключевое поле: {@code true} при неполном пути
     * означало бы, что pathfinder считает цель достигнутой, хотя моб до неё
     * не дойдёт.
     */
    public String describePathStatus(BaseGuardianEntity guard) {
        Path path = guard.getNavigation().getPath();
        if (path == null) {
            return "path=null";
        }
        Node end = path.getEndNode();
        // Только ASCII: консоль Windows ломает кириллицу, а разбирать числа надо.
        return "canReach=" + path.canReach()
                + " distToTarget=" + GuardianSnapshot.fmt(path.getDistToTarget(), 2)
                + " nodes=" + path.getNodeCount()
                + " nextIdx=" + path.getNextNodeIndex()
                + " targetBlk=" + path.getTarget().toShortString()
                + " endNode=" + (end == null ? "-" : end.x + "/" + end.y + "/" + end.z);
    }

    /**
     * Тип проходимости блоков вокруг стража и у цели (замер M8).
     *
     * <p>Проверяемая версия: если блок, в котором стоит страж, помечен не как
     * {@code WALKABLE}, {@code WalkNodeEvaluator} может не отдать соседей —
     * тогда путь вырождается в ОДИН узел независимо от нашего кода.
     */
    public String describePathTypes(BaseGuardianEntity guard) {
        NodeEvaluator evaluator = guard.getNavigation().getNodeEvaluator();
        if (evaluator == null) {
            return "no-nodeEvaluator";
        }
        BlockPos feet = BlockPos.containing(guard.getX(), guard.getY(), guard.getZ());
        BlockPos below = feet.below();
        String inFeet = String.valueOf(evaluator.getBlockPathType(
                guard.level(), feet.getX(), feet.getY(), feet.getZ()));
        String underFeet = String.valueOf(evaluator.getBlockPathType(
                guard.level(), below.getX(), below.getY(), below.getZ()));

        String atTarget = "-";
        LivingEntity target = guard.getTarget();
        if (target != null) {
            BlockPos tp = target.blockPosition();
            atTarget = String.valueOf(evaluator.getBlockPathType(
                    guard.level(), tp.getX(), tp.getY(), tp.getZ()));
        }
        return "inFeet=" + inFeet + " underFeet=" + underFeet + " atTarget=" + atTarget;
    }

    /**
     * Насколько страж сместился по горизонтали с момента последнего урона.
     *
     * <p>Отвечает на вопрос, который не решается снимком: после удара у стены
     * он реально пытается сдвинуться или полностью зафиксирован.
     */
    public String describePostHitDisplacement(BaseGuardianEntity guard) {
        if (this.lastHurtTick < 0) {
            return "-";
        }
        double dx = guard.getX() - this.lastHurtX;
        double dz = guard.getZ() - this.lastHurtZ;
        double moved = Math.sqrt(dx * dx + dz * dz);
        return "moved=" + GuardianSnapshot.fmt(moved, 3)
                + " ticks=" + (guard.tickCount - this.lastHurtTick);
    }

    // ==================== Счётчики ====================

    /** Строка для снимка: сколько раз махнул и сколько раз попал. */
    public String describeAttackCounters() {
        return "swings=" + this.meleeSwingCount + " hits=" + this.meleeHitCount;
    }

    /** Учесть взмах мечом. */
    public void countSwing() {
        if (this.meleeSwingCount < Integer.MAX_VALUE) {
            this.meleeSwingCount++;
        }
    }

    /** Учесть попадание. */
    public void countHit() {
        if (this.meleeHitCount < Integer.MAX_VALUE) {
            this.meleeHitCount++;
        }
    }

    /** Учесть выстрел. */
    public void countShot() {
        this.shotsFired++;
    }

    /** Учесть попадание стрелы. */
    public void countArrowHit(BaseGuardianEntity guard, float amount) {
        this.arrowsHit++;
        this.damageDealt += amount;
        GuardianTrace.event(guard, "попадание стрелы " + GuardianSnapshot.fmt(amount, 1));
    }

    /** Запомнить точку удара — для замера сдвига после отбрасывания. */
    public void noteHurt(BaseGuardianEntity guard) {
        this.lastHurtTick = guard.tickCount;
        this.lastHurtX = guard.getX();
        this.lastHurtZ = guard.getZ();
    }

    public int getShotsFired() {
        return this.shotsFired;
    }

    public int getArrowsHit() {
        return this.arrowsHit;
    }

    public float getDamageDealt() {
        return this.damageDealt;
    }

    // ==================== Снимок ====================

    /**
     * Снимок по требованию — то, что видно в момент «зависания».
     *
     * <p>Пишет одну запись в лог — независимо от флага трассировки, потому что
     * это действие пользователя, а не фоновый шум.
     */
    public void dumpSnapshot(BaseGuardianEntity guard, String reason) {
        StringBuilder sb = new StringBuilder();
        sb.append("СНИМОК g").append(guard.getId())
                .append(" | причина=").append(reason)
                .append(" | state=").append(guard.getAIState())
                .append(" | goals=").append(guard.getActiveGoalNames())
                .append("\n    поз: x=").append(GuardianSnapshot.fmt(guard.getX(), 3))
                .append(" y=").append(GuardianSnapshot.fmt(guard.getY(), 3))
                .append(" z=").append(GuardianSnapshot.fmt(guard.getZ(), 3))
                .append(" | onGround=").append(guard.onGround())
                .append(" | надБлоком=").append(GuardianSnapshot.fmt(
                        this.getHeightAboveBlock(guard), 3))
                .append(" | блокПод=").append(this.getBlockBelowName(guard))
                .append("\n    скорость: dx=").append(GuardianSnapshot.fmt(
                        guard.getDeltaMovement().x, 3))
                .append(" dy=").append(GuardianSnapshot.fmt(guard.getDeltaMovement().y, 3))
                .append(" dz=").append(GuardianSnapshot.fmt(guard.getDeltaMovement().z, 3))
                .append(" | вода=").append(guard.isInWater())
                .append(" | лава=").append(guard.isInLava())
                .append(" | лиана=").append(guard.onClimbable())
                .append(" | hColl=").append(guard.horizontalCollision)
                .append(" | vColl=").append(guard.verticalCollision)
                .append("\n    вход: zza=").append(GuardianSnapshot.fmt(guard.zza, 3))
                .append(" xxa=").append(GuardianSnapshot.fmt(guard.xxa, 3))
                .append(" | jumping=").append(guard.isJumpFlagSet())
                .append(" | источникПрыжка=").append(this.jumpSource.isEmpty() ? "-" : this.jumpSource)
                .append(" | прыжков=").append(this.jumpCount)
                .append("\n    MoveControl: заказ=").append(guard.getMoveControlOperationBeforeTick())
                .append(" после=").append(guard.getMoveControlOperationAfterTick())
                .append(" | strafe=").append(guard.isStrafeStepActive())
                .append(" | keepYaw=").append(guard.isKeepYawOn())
                .append("\n    навигация: done=").append(guard.getNavigation().isDone())
                .append(" stuck=").append(guard.getNavigation().isStuck())
                .append(" | конец=").append(this.describePathEnd(guard))
                .append(" | порогНав=").append(GuardianSnapshot.fmt(
                        guard.getNavigation().getMaxDistanceToWaypoint(), 2))
                .append("\n    M8-path: ").append(this.describePathStatus(guard))
                .append("\n    M8-types: ").append(this.describePathTypes(guard))
                .append("\n    M8-hit: ").append(this.describePostHitDisplacement(guard))
                .append("\n    M8-atk: ").append(this.describeAttackCounters())
                .append("\n    бой: stun=").append(guard.getDamageStunTicks())
                .append(" | еда=").append(guard.isEating())
                .append(" | заряд=").append(guard.getCrossbowChargeTime())
                .append(" | агрессия=").append(guard.isAggressive())
                .append(" | паника=").append(guard.isPanicking())
                .append(" | цель=").append(GuardianSnapshot.targetName(guard))
                .append("\n    курс: yaw=").append(GuardianSnapshot.fmt(guard.getYRot(), 1))
                .append(" bodyYaw=").append(GuardianSnapshot.fmt(guard.yBodyRot, 1))
                .append(" headYaw=").append(GuardianSnapshot.fmt(guard.yHeadRot, 1))
                .append(" wantYaw=").append(GuardianSnapshot.fmt(guard.getDesiredYaw(), 1))
                .append("\n    след(тик y/vy/g/j/zza/xxa/op/stun/hColl): ")
                .append(this.describeMotionTrail());

        GuardianTrace.always(sb.toString());
    }

    // ==================== Замеры для профилирования ====================

    /**
     * Замер перестройки маршрута: время уходит в счётчики {@code /sp_perf}.
     *
     * <p>Сущность и её цели дергают диагностику только отсюда: прямой импорт
     * {@link PerfDiagnostics} размазывал отладочную интеграцию по поведению
     * стража и мешал менять её отдельно.
     *
     * @param nanos длительность перестройки
     */
    public static void addPathRebuild(long nanos) {
        PerfDiagnostics.addPathRebuild(nanos);
    }

    /**
     * Сводка по нагрузке сервера в момент удара по стражу.
     *
     * @param level   серверный уровень
     * @param guardian ударенный страж
     * @param source  источник урона
     * @param amount  величина урона
     */
    public static void onHurt(ServerLevel level, Entity guardian, DamageSource source, float amount) {
        PerfDiagnostics.onGuardianHurt(level, guardian, source, amount);
    }

    /** Включены ли замеры поиска цели ({@code /sp_perf}). */
    public static boolean isTargetSearchMeasured() {
        return PerfDiagnostics.isGuardianTargetDiagnosticsEnabled();
    }

    /**
     * Замер одного прохода поиска цели.
     *
     * @param fromTick {@code true} для обычного тика, {@code false} для проверки
     */
    public static void addTargetSearch(boolean fromTick, long nanos) {
        PerfDiagnostics.addGuardianTargetSearch(fromTick, nanos);
    }

    /**
     * Учесть проверку обзора при поиске цели.
     *
     * @return значение предиката, чтобы вызов оставался в цепочке условий
     */
    public static boolean recordTargetLosCheck() {
        return PerfDiagnostics.recordGuardianTargetLosCheck();
    }
}
