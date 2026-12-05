package com.phian404.survivalpoints.entity.ai;

import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.config.GuardianTuning;
import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.entity.GuardianDiagnostics;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Monster;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.UUID;

/**
 * Поиск цели.
 *
 * <p>Раньше {@code getEntitiesOfClass} вызывался в {@code canUse()}, а тот вызывается
 * каждый тик — то есть поиск монстров шёл постоянно. Теперь пересканирование
 * происходит не чаще одного раза в {@link GuardianTuning#TARGET_SCAN_INTERVAL} тиков.
 */
public class GuardianTargetGoal extends Goal {

    private final BaseGuardianEntity guardian;
    private int lastScanTick = -1000;

    public GuardianTargetGoal(BaseGuardianEntity guardian) {
        this.guardian = guardian;
    }

    @Override
    public boolean canUse() {
        LivingEntity current = this.guardian.getTarget();
        if (current != null && current.isAlive()
                && this.guardian.distanceToSqr(current) < GuardianTuning.TARGET_DROP_DISTANCE
                * GuardianTuning.TARGET_DROP_DISTANCE) {
            // Текущая цель ещё подходит — не ищем новую.
            return false;
        }

        if (this.guardian.tickCount - this.lastScanTick < GuardianTuning.TARGET_SCAN_INTERVAL) {
            return false;
        }

        boolean diag = GuardianDiagnostics.isTargetSearchMeasured();
        long start = diag ? System.nanoTime() : 0L;
        LivingEntity result = this.findNearestMonster();
        if (diag) {
            GuardianDiagnostics.addTargetSearch(false, System.nanoTime() - start);
        }
        return result != null;
    }

    @Override
    public void tick() {
        this.lastScanTick = this.guardian.tickCount;

        boolean diag = GuardianDiagnostics.isTargetSearchMeasured();
        long start = diag ? System.nanoTime() : 0L;
        LivingEntity nearest = this.findNearestMonster();
        if (diag) {
            GuardianDiagnostics.addTargetSearch(true, System.nanoTime() - start);
        }
        if (nearest != null) {
            this.guardian.setTarget(nearest);
        }
    }

    /**
     * Ближайший монстр, пригодный в цель.
     *
     * <p>Кроме типа и живости учитывается память о недостижимых целях: монстр,
     * от которого страж уже отказался (не видно, не достать), не берётся снова,
     * пока не истечёт {@link GuardianTuning#UNREACHABLE_TARGET_COOLDOWN_TICKS}.
     * Без этого поиск назначал того же зомби обратно, и сброс цели не давал
     * никакого эффекта — страж зацикливался «сбросил → назначил».
     *
     * <p><b>Проверка обзора обязательна.</b> Поиск идёт только по расстоянию,
     * поэтому сквозь глухую стену лагеря страж брал в цель монстра снаружи,
     * пять секунд держал его вслепую (до сброса по
     * {@link GuardianTuning#NO_LINE_OF_SIGHT_TICKS}), затем тридцать секунд
     * игнорировал и повторял цикл. Внешне это выглядело как «страж реагирует
     * на мобов за оградой». Видимость считается ванильным
     * {@code hasLineOfSight} по форме коллизии, то есть по сплошному полотну
     * секций и крыльям опор.
     */
    private LivingEntity findNearestMonster() {
        if (this.guardian.level().isClientSide) {
            return null;
        }

        boolean diag = GuardianDiagnostics.isTargetSearchMeasured();
        CampRecord camp = this.camp();
        return this.guardian.level().getEntitiesOfClass(LivingEntity.class,
                        this.guardian.getBoundingBox().inflate(GuardianTuning.TARGET_DETECT_DISTANCE),
                        e -> this.isHostile(e) && e.isAlive()
                                && this.isOnTerritory(camp, e)
                                && !this.guardian.isTargetUnreachable(e)
                                && (diag ? GuardianDiagnostics.recordTargetLosCheck() : true)
                                && this.guardian.hasLineOfSight(e))
                .stream()
                .min(Comparator.comparingDouble(this.guardian::distanceToSqr))
                .orElse(null);
    }

    /** Лагерь стража; {@code null} на клиенте и у стража без лагеря. */
    @Nullable
    private CampRecord camp() {
        if (!(this.guardian.level() instanceof ServerLevel level)) {
            return null;
        }
        UUID campId = this.guardian.getCampId();
        return campId == null ? null : CampManager.getCamp(level, campId);
    }

    /**
     * Враг в зоне боя стража.
     *
     * <p>Бой идёт не на всём расстоянии поиска, а на территории лагеря: двор плюс
     * полоса {@link CampTuning#CAMP_TERRITORY_MARGIN} клеток снаружи забора. Без
     * этой проверки страж у калитки уходил воевать с монстром, который просто
     * шёл мимо лагеря, — двор и территория были одной зоной «по расстоянию».
     * Кто сам ударил стража, — исключение: его бьют в ответ где угодно.
     */
    private boolean isOnTerritory(@Nullable CampRecord camp, LivingEntity entity) {
        if (camp == null || entity == this.guardian.getProvokedBy()) {
            return true;
        }
        return camp.isInsideTerritory(entity.blockPosition());
    }

    /**
     * Кого страж считает врагом: монстров и того, кто его ударил.
     *
     * <p>Без второй части страж забывал игрока навсегда: после удара
     * {@code ModEntityEvents} назначал его целью, но через
     * {@link GuardianTuning#NO_LINE_OF_SIGHT_TICKS} без обзора (игрок убежал)
     * цель сбрасывалась, а поиск искал только {@link Monster} — тот, кто ударил
     * стража, больше не мог стать целью, даже стоя перед ним. Память о
     * нападавшем живёт {@link GuardianTuning#PROVOKED_TARGET_TICKS}.
     */
    private boolean isHostile(LivingEntity entity) {
        if (entity instanceof BaseGuardianEntity) {
            return false;
        }
        return entity instanceof Monster || entity == this.guardian.getProvokedBy();
    }
}
