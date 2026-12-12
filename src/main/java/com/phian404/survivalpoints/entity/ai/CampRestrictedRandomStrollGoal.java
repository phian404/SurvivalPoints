package com.phian404.survivalpoints.entity.ai;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSchedule;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.BaseSurvivorEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;
import net.minecraft.world.level.pathfinder.Path;

import java.util.UUID;

/**
 * Обычная прогулка стража с проверкой закрытых рабочих модулей лагеря.
 *
 * <p>Проверка действует только на свободную прогулку. Боевые Goal и их
 * навигация остаются без изменений.
 */
public class CampRestrictedRandomStrollGoal extends RandomStrollGoal {

    private final BaseSurvivorEntity npc;

    /** Эта прогулка выбрана как вечерний отдых и должна завершиться к ночной смене. */
    private boolean eveningRestWalk;

    public CampRestrictedRandomStrollGoal(BaseSurvivorEntity npc, double speedModifier) {
        // Не блокируем вечернюю прогулку по noActionTime: страж может долго стоять на посту,
        // и стандартный RandomStrollGoal после этого навсегда откажется выбирать маршрут.
        super(npc, speedModifier, 120, false);
        this.npc = npc;
    }

    @Override
    public boolean canUse() {
        if (this.npc instanceof BaseGuardianEntity guardian
                && this.npc.level() instanceof ServerLevel level
                && (CampSchedule.of(level) == CampSchedule.NIGHT
                || CampSchedule.of(level) == CampSchedule.EVENING
                && !guardian.isEveningRestWandering())) {
            return false;
        }
        return super.canUse();
    }

    @Override
    public void start() {
        super.start();
        // RandomStrollGoal строит путь только в start(), поэтому проверяем его
        // после super.start(). Оружие убираем только если маршрут действительно
        // допустим: иначе Goal немедленно завершится и даст заметный flicker.
        this.eveningRestWalk = eveningGuardWander() && pathAllowed();
        if (this.eveningRestWalk) {
            this.npc.setWeaponHolstered(true);
        }
        if (!pathAllowed()) {
            this.npc.getNavigation().stop();
        }
    }

    @Override
    public boolean canContinueToUse() {
        if (this.eveningRestWalk
                && (!(this.npc.level() instanceof ServerLevel level)
                || CampSchedule.of(level) != CampSchedule.EVENING)) {
            return false;
        }
        if (this.npc instanceof BaseGuardianEntity guardian
                && this.npc.level() instanceof ServerLevel level
                && (CampSchedule.of(level) == CampSchedule.NIGHT
                || CampSchedule.of(level) == CampSchedule.EVENING
                && !guardian.isEveningRestWandering())) {
            return false;
        }
        if (!super.canContinueToUse()) {
            return false;
        }
        if (!pathAllowed()) {
            this.npc.getNavigation().stop();
            return false;
        }
        return true;
    }

    @Override
    public void stop() {
        super.stop();
        boolean wasEveningRestWalk = this.eveningRestWalk;
        this.eveningRestWalk = false;
        // Возвращаем оружие только если именно эта вечерняя прогулка его убрала.
        if (wasEveningRestWalk && this.npc instanceof BaseGuardianEntity guardian) {
            guardian.setWeaponHolstered(false);
        }
    }

    /** Только выбранная вечерняя прогулка стража убирает оружие. */
    private boolean eveningGuardWander() {
        return this.npc instanceof BaseGuardianEntity guardian
                && this.npc.level() instanceof ServerLevel level
                && CampSchedule.of(level) == CampSchedule.EVENING
                && guardian.isEveningRestWandering();
    }

    private boolean pathAllowed() {
        if (!(this.npc.level() instanceof ServerLevel level)) {
            return true;
        }
        UUID campId = this.npc.getCampId();
        if (campId == null) {
            return true;
        }
        CampRecord camp = CampManager.getCamp(level, campId);
        if (camp == null) {
            return true;
        }
        Path path = this.npc.getNavigation().getPath();
        if (path == null) {
            return true;
        }
        if (!wanderTargetInside(camp, path)) {
            return false;
        }
        return CampWorkZoneAccess.isWanderPathAllowed(this.npc, camp, path);
    }

    /** Свободная прогулка не выводит жителя за забор: цель остаётся во дворе. */
    private static boolean wanderTargetInside(CampRecord camp, Path path) {
        // Проверяем весь маршрут: внутренняя конечная точка не гарантирует,
        // что путь к ней не пересечёт ограждение.
        for (int i = 0; i < path.getNodeCount(); i++) {
            if (!camp.isInsideCourtyard(path.getNode(i).asBlockPos())) {
                return false;
            }
        }
        return camp.isInsideCourtyard(path.getTarget());
    }
}
