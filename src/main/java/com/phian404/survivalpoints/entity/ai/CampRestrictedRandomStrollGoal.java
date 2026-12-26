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

    public CampRestrictedRandomStrollGoal(BaseSurvivorEntity npc, double speedModifier) {
        // Не блокируем вечернюю прогулку по noActionTime: страж может долго стоять на посту,
        // и стандартный RandomStrollGoal после этого навсегда откажется выбирать маршрут.
        super(npc, speedModifier, 120, false);
        this.npc = npc;
    }

    @Override
    public boolean canUse() {
        return daytime() && super.canUse();
    }

    private boolean daytime() {
        return !(this.npc instanceof BaseGuardianEntity)
                || CampSchedule.of(this.npc.level()) == CampSchedule.DAY;
    }

    @Override
    public void start() {
        super.start();
        if (!pathAllowed()) this.npc.getNavigation().stop();
    }

    @Override
    public boolean canContinueToUse() {
        return daytime() && super.canContinueToUse() && pathAllowed();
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
