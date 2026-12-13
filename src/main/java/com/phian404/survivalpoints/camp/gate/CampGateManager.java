package com.phian404.survivalpoints.camp.gate;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.CampTuning;
import com.phian404.survivalpoints.camp.model.CampPost;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSchedule;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.BaseSurvivorEntity;
import com.phian404.survivalpoints.entity.ai.GuardPostGoal;
import com.phian404.survivalpoints.entity.ai.task.NpcTask;
import com.phian404.survivalpoints.entity.ai.task.NpcTaskController;
import com.phian404.survivalpoints.entity.ai.task.NpcTaskPriority;
import com.phian404.survivalpoints.entity.rules.GateDutyRules;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Обязанность у калитки: кто-то из лагеря должен подойти и переключить створку.
 *
 * <p>Створку переключает только живой NPC: диспетчер выбирает исполнителя и
 * отдаёт ему задачу, а гол жителя доводит его до калитки, разворачивает к ней
 * и переключает створку с замахом руки. Прямого переключения «за лагерь» нет:
 * калитка не должна открываться сама, пока в лагере есть кому это сделать.
 *
 * <p>Порядок выбора — приоритет стража. Если страж на вышке, задача ждёт
 * завершения спуска по лестнице и не передаётся случайному жителю. Вечером
 * TENT/CAMPFIRE также сохраняют отдых до ночи. Свободный житель становится
 * резервным исполнителем, если стражей нет или они заняты боем/другой задачей.
 * Если исполнитель не справился за {@link CampTuning#CAMP_GATE_DUTY_TIMEOUT}
 * тиков (10 секунд), он получает отказ, и задача уходит следующему.
 *
 * <p>Створка закрывается только когда в лагере никого нет за забором, иначе
 * житель остался бы снаружи до утра.
 *
 * <p>Runtime-состояние не сохраняется: после перезагрузки расхождение снова
 * видно по блоку.
 */
public final class CampGateManager {

    /** Тип задачи «закрыть створку». */
    public static final String TYPE_CLOSE = "camp_gate_close";
    /** Тип задачи «открыть створку». */
    public static final String TYPE_OPEN = "camp_gate_open";

    @Nullable
    private Duty duty;

    /**
     * Сверить створку с расписанием и выдать задачу, если она нужна.
     *
     * @param level    серверный уровень
     * @param record   лагерь
     * @param schedule текущая фаза суток
     * @param now      игровое время
     */
    public void refresh(ServerLevel level, CampRecord record, CampSchedule schedule, long now) {
        BlockPos gatePos = record.getGatePos();
        if (gatePos == null) {
            this.duty = null;
            return;
        }
        BlockState state = level.getBlockState(gatePos);
        if (!(state.getBlock() instanceof DoorBlock)) {
            this.duty = null;
            return;
        }

        boolean desiredOpen = schedule.isWorkTime() && !record.isClosed();
        boolean gateOpen = state.getValue(DoorBlock.OPEN);
        GateDutyRules.Duty needed = GateDutyRules.duty(desiredOpen, gateOpen);
        if (needed == GateDutyRules.Duty.NONE) {
            this.duty = null;
            return;
        }

        List<BaseSurvivorEntity> residents = residents(level, record);
        if (needed == GateDutyRules.Duty.CLOSE && schedule == CampSchedule.EVENING
                && hasEveningRestingGuard(residents)) {
            // Если страж выбрал TENT/CAMPFIRE, не прерываем его занятие:
            // ночью он проснётся и сможет закрыть створку. Если стража нет,
            // обычный житель получает обязанность уже вечером.
            this.duty = null;
            return;
        }
        if (needed == GateDutyRules.Duty.CLOSE
                && !GateDutyRules.mayClose(anyoneOutside(record, residents, schedule))) {
            // Кто-то идёт домой: калитка ждёт его, задачу не выдаём.
            this.duty = null;
            return;
        }

        boolean opening = needed == GateDutyRules.Duty.OPEN;
        if (this.duty == null || this.duty.opening != opening) {
            this.duty = new Duty(new NpcTask(NpcTaskPriority.WORK,
                    opening ? TYPE_OPEN : TYPE_CLOSE, gatePos, record.getId()), opening);
        }

        this.duty.expire(residents, now);
        if (this.duty.assignedTo == null) {
            BaseSurvivorEntity next = choose(level, record, residents, this.duty, schedule, now);
            if (next != null) {
                this.duty.assign(next.getIdentityId(), now);
            }
        }
    }

    /**
     * Взять обязанность, если она назначена этому жителю.
     *
     * <p>Исполнителя выбирает диспетчер, поэтому {@code take} — не «кто первый
     * прибежал», а «кому выдали»: иначе к створке бежали все свободные сразу.
     *
     * @return задача или {@code null}, если она не для этого жителя
     */
    @Nullable
    public NpcTask take(CampRecord record, BaseSurvivorEntity npc, long now) {
        Duty current = this.duty;
        if (current == null || current.assignedTo == null
                || !current.assignedTo.equals(npc.getIdentityId())) {
            return null;
        }
        if (npc.getCampId() == null || !npc.getCampId().equals(record.getId())) {
            return null;
        }
        NpcTaskController controller = CampManager.taskController(npc.getIdentityId());
        if (!GateDutyRules.freeForDuty(npc.getTarget() != null, controller.current() != null)) {
            return null;
        }
        return current.task;
    }

    /** Действительна ли ещё эта задача (её не сняли и не заменили). */
    public boolean isCurrent(UUID taskId) {
        return this.duty != null && this.duty.task.getId().equals(taskId);
    }

    /** Кому выдана задача сейчас (для отладки и тестов); {@code null} — никому. */
    @Nullable
    public UUID assignedTo() {
        return this.duty == null ? null : this.duty.assignedTo;
    }

    /** Освободить исполнителя без отказа: гол прервали, житель не виноват. */
    public void release(NpcTask task) {
        if (isCurrent(task.getId()) && this.duty != null) {
            this.duty.assignedTo = null;
            this.duty.assignedAt = 0L;
        }
    }

    /** Задача выполнена: створка уже переключена. */
    public void complete(NpcTask task) {
        if (isCurrent(task.getId())) {
            this.duty = null;
        }
    }

    /**
     * Исполнитель не смог дойти или переключить: он получает отказ, задача
     * уходит следующему — стражу, если тот освободился, или другому жителю.
     */
    public void markFailed(NpcTask task, long now) {
        if (!isCurrent(task.getId()) || this.duty == null) {
            return;
        }
        if (this.duty.assignedTo != null) {
            this.duty.failedAt.put(this.duty.assignedTo, now);
        }
        this.duty.assignedTo = null;
        this.duty.assignedAt = 0L;
    }

    /** Забыть состояние (удаление лагеря, остановка сервера). */
    public void clear() {
        this.duty = null;
    }

    /**
     * Выбрать исполнителя: страж в приоритете, иначе случайный свободный житель.
     *
     * @return житель или {@code null}, если свободных нет
     */
    @Nullable
    private static BaseSurvivorEntity choose(ServerLevel level, CampRecord record,
                                             List<BaseSurvivorEntity> residents, Duty duty,
                                             CampSchedule schedule, long now) {
        BaseSurvivorEntity guard = null;
        boolean guardWaitingOnTower = false;
        List<BaseSurvivorEntity> free = new ArrayList<>();
        for (BaseSurvivorEntity npc : residents) {
            if (!duty.mayTake(npc, now)) {
                continue;
            }
            if (npc instanceof BaseGuardianEntity guardian) {
                // TENT/CAMPFIRE сохраняют вечерний отдых: refresh() откладывает
                // задачу до ночи. WANDER, напротив, должен сам пройти через калитку.
                if (schedule == CampSchedule.EVENING && !guardian.isEveningRestWandering()) {
                    continue;
                }
                if (onTowerDuty(record, npc, schedule)) {
                    // Не отдаём обязанность случайному жителю, пока страж на вышке.
                    // Сначала просим GuardPostGoal спустить его по лестнице; после
                    // спуска следующий refresh назначит калитку тому же стражу.
                    requestTowerDescent(level, record, guardian);
                    guardWaitingOnTower = true;
                    continue;
                }
                if (guard == null) {
                    guard = npc;
                }
                continue;
            }
            free.add(npc);
        }
        if (guard != null) {
            return guard;
        }
        // Наличие свободного стража на вышке блокирует резервное назначение жителя.
        if (guardWaitingOnTower || free.isEmpty()) {
            return null;
        }
        return free.get(level.random.nextInt(free.size()));
    }

    /** Запросить у GuardPostGoal штатный спуск стража с назначенной вышки. */
    private static void requestTowerDescent(ServerLevel level, CampRecord record,
                                            BaseGuardianEntity guardian) {
        CampPost post = record.getPostOf(guardian.getIdentityId());
        if (post == null || post.getType() != CampPost.Type.TOWER) {
            return;
        }
        for (WrappedGoal wrapped : guardian.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof GuardPostGoal goal) {
                goal.requestGateDutyDescent(level, post);
                return;
            }
        }
    }

    /** Страж дежурит или ещё спускается с вышки: снимать его ради калитки нельзя. */
    private static boolean onTowerDuty(CampRecord record, BaseSurvivorEntity npc,
                                       CampSchedule schedule) {
        if (npc instanceof BaseGuardianEntity guard && guard.isLeavingTower()) {
            // Смена фазы уже потребовала спуск: не перехватываем движение.
            return true;
        }
        if (schedule != CampSchedule.NIGHT && schedule != CampSchedule.EVENING) {
            return false;
        }
        CampPost post = record.getPostOf(npc.getIdentityId());
        if (post == null || post.getType() != CampPost.Type.TOWER
                || post.getPos().getY() - record.getCenter().getY() < 2) {
            return false;
        }
        BlockPos tower = post.getPos();
        int dx = npc.blockPosition().getX() - tower.getX();
        int dz = npc.blockPosition().getZ() - tower.getZ();
        // Высота проверяется отдельно: страж у основания уже закончил спуск.
        return npc.getY() > tower.getY() - 1.2D && dx * dx + dz * dz <= 9;
    }

    /**
     * Жители лагеря в радиусе возврата.
     *
     * <p>Радиус берётся с запасом {@link CampTuning#CAMP_GATE_RETURN_REACH}: за
     * забором может быть житель, который ещё идёт домой, и его нельзя терять
     * из виду при решении о закрытии.
     */
    private static List<BaseSurvivorEntity> residents(ServerLevel level, CampRecord record) {
        BlockPos center = record.getCenter();
        int radius = record.getRadius();
        int reach = radius + CampTuning.CAMP_GATE_RETURN_REACH;
        AABB bounds = new AABB(
                center.getX() - reach, level.getMinBuildHeight(), center.getZ() - reach,
                center.getX() + reach + 1, level.getMaxBuildHeight(), center.getZ() + reach + 1);
        List<BaseSurvivorEntity> found = new ArrayList<>();
        for (BaseSurvivorEntity npc : level.getEntitiesOfClass(BaseSurvivorEntity.class, bounds)) {
            if (record.getId().equals(npc.getCampId()) && npc.isAlive()) {
                found.add(npc);
            }
        }
        return found;
    }

    /** Есть ли страж, чей вечерний отдых нельзя прерывать закрытием калитки. */
    private static boolean hasEveningRestingGuard(List<BaseSurvivorEntity> residents) {
        for (BaseSurvivorEntity npc : residents) {
            if (npc instanceof BaseGuardianEntity guardian
                    && guardian.isEveningRestSelected()
                    && !guardian.isEveningRestWandering()) {
                return true;
            }
        }
        return false;
    }

    /** Кто-то из лагеря за забором и не на посту во дворе. */
    private static boolean anyoneOutside(CampRecord record, List<BaseSurvivorEntity> residents,
                                         CampSchedule schedule) {
        for (BaseSurvivorEntity npc : residents) {
            // Вечерний страж с выбранной прогулкой может быть единственным
            // жителем снаружи. Если он на вышке, choose() сначала запросит спуск,
            // а назначение задачи калитки подождёт, пока он окажется во дворе.
            if (schedule == CampSchedule.EVENING
                    && npc instanceof BaseGuardianEntity guardian
                    && guardian.isEveningRestWandering()) {
                continue;
            }
            // Страж, назначенный на вышку, может находиться за периметром.
            // При открытой калитке он должен получить путь внутрь и закрыть её,
            // а не блокировать собственную обязанность признаком «кто-то снаружи».
            CampPost assignedPost = record.getPostOf(npc.getIdentityId());
            if (npc instanceof BaseGuardianEntity guardian && guardian.getTarget() == null
                    && assignedPost != null && assignedPost.getType() == CampPost.Type.TOWER
                    && (onTowerDuty(record, npc, schedule)
                    || !record.isInsideCourtyard(npc.blockPosition()))) {
                continue;
            }
            BlockPos pos = npc.blockPosition();
            if (!record.isInsideCourtyard(pos) && !atPostInside(record, pos)) {
                return true;
            }
        }
        return false;
    }

    /** Стоит ли житель на клетке поста, который находится во дворе. */
    private static boolean atPostInside(CampRecord record, BlockPos pos) {
        for (CampPost post : record.getPosts()) {
            BlockPos cell = post.getPos();
            if (!record.isInsideCourtyard(cell)) {
                continue;
            }
            int dx = cell.getX() - pos.getX();
            int dz = cell.getZ() - pos.getZ();
            if (dx * dx + dz * dz <= 1 && Math.abs(cell.getY() - pos.getY()) <= 2) {
                return true;
            }
        }
        return false;
    }

    /** Выданная задача и её состояние. */
    private static final class Duty {

        private final NpcTask task;
        private final boolean opening;
        /** Кому и когда уже отказано: после паузы житель может попробовать снова. */
        private final Map<UUID, Long> failedAt = new HashMap<>();
        @Nullable
        private UUID assignedTo;
        private long assignedAt;

        private Duty(NpcTask task, boolean opening) {
            this.task = task;
            this.opening = opening;
        }

        /** Исполнитель пропал или не уложился в отведённое время. */
        private void expire(List<BaseSurvivorEntity> residents, long now) {
            if (this.assignedTo == null) {
                return;
            }
            boolean present = false;
            for (BaseSurvivorEntity npc : residents) {
                if (this.assignedTo.equals(npc.getIdentityId())) {
                    present = true;
                    break;
                }
            }
            if (!present) {
                // Ушёл из мира или из лагеря: исполнителя больше нет.
                this.failedAt.put(this.assignedTo, now);
                this.assignedTo = null;
                this.assignedAt = 0L;
                return;
            }
            if (GateDutyRules.expired(this.assignedAt, now,
                    CampTuning.CAMP_GATE_DUTY_TIMEOUT)) {
                // Не успел за 10 секунд — задача уходит другому свободному.
                this.failedAt.put(this.assignedTo, now);
                this.assignedTo = null;
                this.assignedAt = 0L;
            }
        }

        /** Житель может взяться: жив, не в бою и без своей задачи.
         * Спящего мирного жителя можно разбудить ради обязательного закрытия калитки:
         * CampGateDutyGoal имеет приоритет выше CampRestGoal и вытеснит сон на время работы.
         */
        private boolean mayTake(BaseSurvivorEntity npc, long now) {
            if (this.assignedTo != null || npc.getTarget() != null) {
                return false;
            }
            Long refusedAt = this.failedAt.get(npc.getIdentityId());
            if (refusedAt != null && now - refusedAt < CampTuning.CAMP_GATE_DUTY_COOLDOWN) {
                // Недавно не справился: даём паузу, но не вычёркиваем навсегда —
                // иначе застрявшая створка осталась бы такой до смены фазы.
                return false;
            }
            NpcTaskController controller = CampManager.taskController(npc.getIdentityId());
            return GateDutyRules.freeForDuty(false, controller.current() != null);
        }

        private void assign(UUID npc, long now) {
            this.assignedTo = npc;
            this.assignedAt = now;
        }
    }
}
