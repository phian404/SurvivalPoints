package com.phian404.survivalpoints.entity.ai;

import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.init.GuardianFeatureFlags;
import com.phian404.survivalpoints.init.GuardianTrace;
import com.phian404.survivalpoints.init.GuardianTuning;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Бой на расстоянии и ответ на зов о помощи.
 *
 * <p>Работает ТОЛЬКО в состоянии {@link BaseGuardianEntity.GuardianState#RANGED}.
 * Два режима:
 * <ul>
 *   <li><b>Сбор</b> — страж принял призыв союзника и идёт к точке сбора.</li>
 *   <li><b>Бой</b> — страж один раз сближается до рабочей дистанции, занимает
 *       <b>рубеж</b> и больше за врагом не идёт: если враг подошёл слишком близко —
 *       отходит на занятую позицию, если отошёл далеко — стоит и стреляет.
 *       Разворот тела всегда лицом к врагу.</li>
 * </ul>
 *
 * <p>Движение — ванильное:
 * <ul>
 *   <li><b>Сближение</b> — маршрут ({@code navigation.moveTo}): тело ведёт путь,
 *       голка смотрит на врага;</li>
 *   <li><b>Отход</b> — шаг назад относительно курса тела ({@code MoveControl.strafe}):
 *       страж пятится, оставаясь лицом к врагу;</li>
 *   <li><b>Стоять на рубеже</b> — вход движения обнуляется, страж стоит.</li>
 * </ul>
 */
public class GuardianRangedAttackGoal extends Goal {

    private final BaseGuardianEntity guardian;
    private LivingEntity target;

    /** Цель, для которой страж уже выходил на рабочий рубеж. */
    private LivingEntity standoffTarget;

    /** Сколько тиков подряд на занятом рубеже нет линии огня. */
    private int blindTicks;

    /** Сколько тиков подряд дистанция держится ниже порога начала отхода. */
    private int enterTicks;

    /** Сколько тиков подряд дистанция держится выше порога выхода из отхода. */
    private int exitTicks;

    /** Дистанция до цели в начале текущей аварийной попытки. */
    private double emergencyStartDistance;

    public GuardianRangedAttackGoal(BaseGuardianEntity guardian) {
        this.guardian = guardian;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        // Дальний бой — это «есть цель и это не ближний бой». Меч-гол забирает
        // цель себе на близкой дистанции (и уступает крипера), поэтому явная
        // проверка дистанции здесь не нужна: порядок регистрации решает (К1/К2).
        this.target = this.guardian.getTarget();
        if (this.target == null || !this.target.isAlive()) {
            return false;
        }
        if (!this.guardian.isAlive()) {
            return false;
        }
        return this.guardian.isPanicking() || !this.guardian.isMeleeActive();
    }

    @Override
    public boolean canContinueToUse() {
        // Гол обязан сверяться с целью сущности, а не только со своей ссылкой.
        // BaseGuardianEntity сбрасывает цель, когда та ушла из виду или слишком
        // далеко (validateTarget). Раньше гол этого не замечал: оставался
        // запущенным со старой целью, каждый тик держал рубеж и обнулял
        // маршрут. Страж замирал, оружие не поднималось (getTarget() уже null),
        // и выстрелов не было ни по старой цели, ни по новой.
        return this.target != null && this.target == this.guardian.getTarget()
                && this.target.isAlive()
                && this.guardian.isAlive()
                && (this.guardian.isPanicking() || !this.guardian.isMeleeActive());
    }

    @Override
    public void start() {
        this.guardian.resetNavigationTarget();
        this.blindTicks = 0;
        // Флаг рабочего рубежа намеренно НЕ сбрасывается здесь: гол перезапускается
        // при каждом переходе MELEE ↔ RANGED, и сброс в этом месте возвращал
        // качели «приблизился — отошёл — приблизился». Рубеж сбрасывается только
        // при смене цели, уходе в панику и потере цели — см. BaseGuardianEntity.
    }

    @Override
    public void stop() {
        if (this.target != null && this.guardian.isAlive()
                && this.guardian.getTarget() != this.target) {
            GuardianTrace.event(this.guardian, "цель потеряна — выхожу из боя");
        }
        this.guardian.getNavigation().stop();
        this.guardian.standStill();
    }

    /**
     * Гол должен тикать каждый тик (20 Гц), а не через тик (10 Гц).
     *
     * <p>Ванильный {@code Mob.serverAiStep()} тикает голы полностью только на
     * чётных тиках, а на нечётных — только те, у которых
     * {@code requiresUpdateEveryTick() == true}. Без этого сближение, отход и
     * смена режима внутри гола обновлялись бы вдвое реже: движение шло рывками,
     * а реакция на приблизившегося врага запаздывала до 2 тиков.
     */
    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (this.target == null || this.target != this.guardian.getTarget()) {
            return;
        }

        // --- Режим сбора: идём к точке, где звал союзник ---
        if (this.guardian.hasRallyPoint()) {
            BlockPos point = this.guardian.getRallyPoint();
            if (point != null) {
                double dx = point.getX() + 0.5D - this.guardian.getX();
                double dz = point.getZ() + 0.5D - this.guardian.getZ();
                double distSq = dx * dx + dz * dz;

                if (distSq > GuardianTuning.RALLY_ARRIVE_DISTANCE * GuardianTuning.RALLY_ARRIVE_DISTANCE) {
                    this.guardian.followPath(point.getX() + 0.5D, point.getY(), point.getZ() + 0.5D,
                            GuardianTuning.RALLY_SPEED);
                    return;
                }

                // Дошли — призыв выполнен, дальше работаем с целью.
                this.guardian.clearRally();
            }
        }

        // --- Бой на расстоянии ---
        double distance = this.guardian.distanceTo(this.target);

        // Смена цели — новый бой, рабочий рубеж достигается заново.
        if (this.standoffTarget != this.target) {
            this.standoffTarget = this.target;
            this.guardian.resetStandoff();
            this.blindTicks = 0;
        }

        boolean standoffEnabled = GuardianFeatureFlags.isEnabled(GuardianFeatureFlags.Flag.STANDOFF);

        // Линия огня проверяется один раз за тик: от неё зависит и поза оружия
        // (BaseGuardianEntity.updateWeaponRaised), и решение занять рубеж.
        boolean visible = this.guardian.getSensing().hasLineOfSight(this.target);

        // Дежурный на вышке ведёт огонь с настила: и сближение, и пятящийся
        // отход увели бы его с поста. Меч-гол ближнего боя этим не отключён —
        // он перехватывает врага, который поднялся на вышку.
        if (this.guardian.isOnTowerDuty()) {
            this.holdPosition();
            return;
        }

        if (standoffEnabled && this.guardian.isStandoffReached()) {
            // Рубеж занят. Сближаться больше НЕЛЬЗЯ — именно это и давало
            // «приблизился — отошёл — приблизился»: стоило врагу отойти, и страж
            // снова к нему подходил. Теперь сближение бывает ровно один раз.
            //
            // Отход здесь — тактическая подготовка: сначала вернуть дистанцию,
            // и только потом целиться. Решение принимает updateRetreat().
            if (this.updateRetreat(distance)) {
                return;
            }
            if (!visible) {
                // Рубеж есть, а цели не видно: оружие не поднимается и выстрелов
                // не будет. Несколько тиков ждём (цель нырнула за укрытие на
                // мгновение), потом рубеж сдаём и выходим из-за препятствия.
                // Паника не двигает рубеж: паникующий страж не идёт на врага.
                if (this.guardian.isPanicking()) {
                    this.holdPosition();
                    return;
                }
                this.blindTicks++;
                if (this.blindTicks < GuardianTuning.STANDOFF_BLIND_TICKS) {
                    this.holdPosition();
                    return;
                }
                GuardianTrace.event(this.guardian, "рубеж без линии огня — меняю позицию");
                this.guardian.resetStandoff();
                this.blindTicks = 0;
                // Рубеж сдан — проваливаемся к сближению ниже.
            } else {
                this.blindTicks = 0;
                this.holdPosition();
                return;
            }
        }

        if (standoffEnabled && !visible && !this.guardian.isPanicking()) {
            // Рабочий рубеж ещё не занят, а цели не видно: занимать его здесь
            // нельзя — страж замер бы слепым. Сближаемся по маршруту, пока цель
            // не появится в поле зрения, и только потом встаём на рубеж.
            this.guardian.followPath(this.target.getX(), this.target.getY(), this.target.getZ(),
                    GuardianTuning.ADVANCE_SPEED);
            return;
        }

        if (distance > GuardianTuning.IDEAL_MAX_DISTANCE) {
            // Ещё не вышли на рабочую дистанцию — сближаемся по маршруту.
            // Это происходит один раз за бой: дальше страж держит занятую
            // позицию и не лезет обратно, даже если враг отошёл.
            this.guardian.followPath(this.target.getX(), this.target.getY(), this.target.getZ(),
                    GuardianTuning.ADVANCE_SPEED);
            return;
        }

        // Дошли до рабочей дистанции — занимаем рубеж и запоминаем его точку.
        if (standoffEnabled) {
            this.guardian.setStandoffReached(this.guardian.position());
            GuardianTrace.event(this.guardian, "занял рубеж");
        }
        this.holdPosition();
    }

    /**
     * Стоять на месте: обнуляем вход движения и гасим навигацию.
     *
     * <p>Навигацию обязательно сбрасываем: иначе маршрут (а с ним прыжки
     * ванильного MoveControl) продолжает вести стража по старой цели.
     */
    private void holdPosition() {
        this.guardian.standStill();
    }

    /**
     * Решение об отходе на занятом рубеже.
     *
     * <p>Состояния: {@code HOLD} (стоим и работаем по цели), {@code DISENGAGE}
     * (подготовительный отход: дистанция важнее прицела) и {@code LAST_STAND}
     * (отход исчерпал себя — стоим и стреляем, новая попытка не сразу).
     *
     * <p>Порядок проверок важен:
     * <ol>
     *   <li>аварийный отход важнее любых блокировок;</li>
     *   <li>начатый отход продолжается до выполнения своего условия;</li>
     *   <li>новый подготовительный отход не начинается, пока идёт прицел или
     *       перезарядка, действует пауза или аварийный отход ещё «остывает».</li>
     * </ol>
     *
     * @return true, если гол уже распорядился движением в этом тике
     */
    private boolean updateRetreat(double distance) {
        if (this.guardian.isEmergencyRetreat()) {
            return this.tickEmergencyRetreat(distance);
        }
        if (this.guardian.isPrepRetreat()) {
            return this.tickPrepRetreat(distance);
        }

        // --- Аварийный отход: враг вплотную ---
        if (distance <= GuardianTuning.RETREAT_EMERGENCY_DISTANCE
                && this.guardian.isEmergencyReady()
                && !this.guardian.isEmergencyLocked()) {
            this.beginEmergencyRetreat(distance);
            return true;
        }

        if (!this.guardian.isRetreatOnCooldown()
                && !this.guardian.isAimInProgress()
                && distance < GuardianTuning.RETREAT_START_DISTANCE) {
            this.enterTicks++;
        } else {
            this.enterTicks = 0;
        }
        if (this.enterTicks >= GuardianTuning.RETREAT_ENTER_DWELL_TICKS) {
            this.enterTicks = 0;
            this.beginPrepRetreat(distance);
            return true;
        }
        return false;
    }

    private void beginPrepRetreat(double distance) {
        this.guardian.beginRetreat(BaseGuardianEntity.RetreatMode.PREP);
        this.exitTicks = 0;
        this.blindTicks = 0;
        GuardianTrace.event(this.guardian, "отход: готовлю дистанцию dist=" + round1(distance)
                + " aim=" + this.guardian.getGunAimTicks());
    }

    private void beginEmergencyRetreat(double distance) {
        this.guardian.beginRetreat(BaseGuardianEntity.RetreatMode.EMERGENCY);
        this.exitTicks = 0;
        this.emergencyStartDistance = distance;
        GuardianTrace.event(this.guardian, "отход: аварийный dist=" + round1(distance));
    }

    /**
     * Итог аварийной попытки по дистанции до той же цели в начале и в конце.
     *
     * <p>Безопасная дистанция — успех; заметный прирост без неё — частичный
     * успех; почти нулевой прирост — неудача. Порог прироста задан в
     * {@link GuardianTuning#RETREAT_EMERGENCY_PROGRESS_DISTANCE}.
     */
    public static BaseGuardianEntity.EmergencyOutcome classifyEmergencyOutcome(
            double startDistance, double endDistance) {
        if (endDistance >= GuardianTuning.RETREAT_EMERGENCY_STOP_DISTANCE) {
            return BaseGuardianEntity.EmergencyOutcome.SUCCESS;
        }
        if (endDistance - startDistance >= GuardianTuning.RETREAT_EMERGENCY_PROGRESS_DISTANCE) {
            return BaseGuardianEntity.EmergencyOutcome.PARTIAL;
        }
        return BaseGuardianEntity.EmergencyOutcome.FAILURE;
    }

    /** Подготовительный отход: пятится, пока дистанция не вернётся или не выйдет время. */
    private boolean tickPrepRetreat(double distance) {
        int elapsed = this.guardian.getAgeTicks() - this.guardian.getRetreatStartedTick();
        // Минимальная длительность: даже если враг отошёл на первом тике,
        // страж доводит шаг назад и не дёргается вперёд-назад у границы.
        if (elapsed >= GuardianTuning.RETREAT_MIN_TICKS
                && distance >= GuardianTuning.RETREAT_STOP_DISTANCE
                && ++this.exitTicks >= GuardianTuning.RETREAT_EXIT_DWELL_TICKS) {
            this.exitTicks = 0;
            this.guardian.endRetreat();
            this.guardian.standStill();
            return true;
        }
        if (distance < GuardianTuning.RETREAT_STOP_DISTANCE
                || elapsed < GuardianTuning.RETREAT_MIN_TICKS) {
            this.exitTicks = 0;
        }

        if (elapsed >= GuardianTuning.RETREAT_TIMEOUT_TICKS
                || this.reachedBackstepLimit()) {
            // Не вышло: дальше пятиться бессмысленно. Стоим и работаем по цели.
            this.guardian.lastStand();
            this.guardian.standStill();
            GuardianTrace.event(this.guardian, "отход: последний рубеж, dist=" + round1(distance)
                    + " тиков=" + elapsed);
            return true;
        }
        this.stepBack(distance);
        return true;
    }

    /** Аварийный отход: короткий шаг назад, потом снова бой. */
    private boolean tickEmergencyRetreat(double distance) {
        int elapsed = this.guardian.getAgeTicks() - this.guardian.getRetreatStartedTick();
        if (distance >= GuardianTuning.RETREAT_EMERGENCY_STOP_DISTANCE
                || elapsed >= GuardianTuning.RETREAT_EMERGENCY_TICKS) {
            BaseGuardianEntity.EmergencyOutcome outcome =
                    classifyEmergencyOutcome(this.emergencyStartDistance, distance);
            this.guardian.noteEmergencyOutcome(outcome);
            this.guardian.endRetreat();
            this.guardian.standStill();
            if (outcome == BaseGuardianEntity.EmergencyOutcome.FAILURE
                    && this.guardian.isEmergencyLocked()) {
                GuardianTrace.event(this.guardian, "отход: аварийный заперт до смены цели, dist="
                        + round1(distance));
            }
            return true;
        }
        this.stepBack(distance);
        return true;
    }

    private boolean reachedBackstepLimit() {
        Vec3 anchor = this.guardian.getStandoffAnchor();
        if (anchor == null) {
            return false;
        }
        return this.guardian.position().subtract(anchor).length()
                > GuardianTuning.RETREAT_MAX_BACKSTEP;
    }

    /**
     * Один шаг назад от врага, лицом к нему.
     *
     * <p>Курс тела остаётся на цели (strafeRetreat), скорость не режется
     * множителем стойки. Стена — короткий обход по маршруту, и только если
     * и он не помогает, страж стоит на месте до конца таймбокса.
     */
    private void stepBack(double distance) {
        Vec3 away = this.guardian.position().subtract(this.target.position());
        if (away.lengthSqr() < 1.0E-6D) {
            this.guardian.standStill();
            return;
        }
        if (this.guardian.horizontalCollision) {
            Vec3 fleePoint = this.guardian.position().add(away.normalize().scale(2.0D));
            this.guardian.followPath(fleePoint.x, this.guardian.getY(), fleePoint.z,
                    GuardianTuning.TACTICAL_RETREAT_SPEED);
            return;
        }
        this.guardian.strafeRetreat(-1.0F, 0.0F, GuardianTuning.TACTICAL_RETREAT_SPEED);
        if (distance < GuardianTuning.RETREAT_EMERGENCY_DISTANCE) {
            // Вплотную strafe может не справиться — толкаем корпус напрямую.
            this.guardian.moveDirectly(away.normalize(), GuardianTuning.TACTICAL_RETREAT_SPEED);
        }
    }

    private static double round1(double value) {
        return Math.round(value * 10.0D) / 10.0D;
    }
}
