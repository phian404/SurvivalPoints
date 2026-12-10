package com.phian404.survivalpoints.camp.gate;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.CampTuning;
import com.phian404.survivalpoints.camp.model.CampPost;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSchedule;
import com.phian404.survivalpoints.entity.BaseSurvivorEntity;
import com.phian404.survivalpoints.entity.ai.task.NpcTask;
import com.phian404.survivalpoints.entity.ai.task.NpcTaskController;
import com.phian404.survivalpoints.entity.ai.task.NpcTaskPriority;
import com.phian404.survivalpoints.entity.role.SurvivorRole;
import com.phian404.survivalpoints.entity.rules.GateDutyRules;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Обязанность у калитки: кто-то из лагеря должен подойти и переключить створку.
 *
 * <p>Диспетчер живёт рядом с {@code CampFarmManager} и работает так же: создаёт
 * {@link NpcTask}, отдаёт её свободному жителю, держит резервацию и снимает её
 * при отказе или успехе. Задачу берут сами Goals жителей, принудительного
 * назначения нет.
 *
 * <p>Створка закрывается только когда в лагере никого нет за забором, иначе
 * житель остался бы снаружи до утра. Если свободного жителя нет вовсе или
 * никто не взялся за задачу за {@code CAMP_GATE_DUTY_TIMEOUT}, створка
 * переключается напрямую — лагерь не должен оставаться открытым на ночь.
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
    private boolean guardAvailable;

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

        Scan scan = scanResidents(level, record);
        this.guardAvailable = scan.guardAvailable;

        boolean desiredOpen = schedule.isWorkTime() && !record.isClosed();
        boolean gateOpen = state.getValue(DoorBlock.OPEN);
        GateDutyRules.Duty needed = GateDutyRules.duty(desiredOpen, gateOpen);
        if (needed == GateDutyRules.Duty.NONE) {
            this.duty = null;
            return;
        }

        if (needed == GateDutyRules.Duty.CLOSE && !GateDutyRules.mayClose(scan.residentOutside)) {
            // Кто-то идёт домой: калитка ждёт его, задачу не выдаём.
            this.duty = null;
            return;
        }

        String type = needed == GateDutyRules.Duty.OPEN ? TYPE_OPEN : TYPE_CLOSE;
        if (this.duty == null || !this.duty.task.getType().equals(type)) {
            this.duty = new Duty(new NpcTask(NpcTaskPriority.WORK, type, gatePos, record.getId()), now);
        }
        if (this.duty.reservedBy != null
                && now - this.duty.reservedAt > CampTuning.CAMP_GATE_RESERVATION_TTL) {
            // Исполнитель пропал (выгрузка, смерть без освобождения) — пусть возьмёт другой.
            this.duty.reservedBy = null;
        }

        boolean fallback = this.duty.reservedBy == null
                && GateDutyRules.applyDirectly(scan.eligibleResident, this.duty.startedAt, now,
                CampTuning.CAMP_GATE_DUTY_TIMEOUT);
        if (fallback) {
            DoorBlock door = (DoorBlock) state.getBlock();
            door.setOpen(null, level, state, gatePos, needed == GateDutyRules.Duty.OPEN);
            this.duty = null;
        }
    }

    /**
     * Взять обязанность, если она сейчас свободна и житель вправе её взять.
     *
     * <p>Метод вызывается из {@code canUse()} голa, поэтому резервирует
     * исполнителя сразу: иначе несколько жителей побежали бы к одной створке.
     *
     * @return задача или {@code null}, если брать нечего или нельзя
     */
    @Nullable
    public NpcTask take(CampRecord record, BaseSurvivorEntity npc, long now) {
        Duty current = this.duty;
        if (current == null || current.availableAt > now || current.reservedBy != null) {
            return null;
        }
        if (npc.isSleeping() || npc.getCampId() == null || !npc.getCampId().equals(record.getId())) {
            return null;
        }
        NpcTaskController controller = CampManager.taskController(npc.getIdentityId());
        if (!GateDutyRules.freeForDuty(npc.getTarget() != null, controller.current() != null)) {
            return null;
        }
        boolean guardian = npc.getRole() == SurvivorRole.GUARDIAN;
        if (!GateDutyRules.mayTake(guardian, this.guardAvailable, current.startedAt, now,
                CampTuning.CAMP_GATE_GUARD_WINDOW)) {
            return null;
        }
        current.reservedBy = npc.getIdentityId();
        current.reservedAt = now;
        return current.task;
    }

    /** Действительна ли ещё эта задача (её не сняли и не заменили). */
    public boolean isCurrent(UUID taskId) {
        return this.duty != null && this.duty.task.getId().equals(taskId);
    }

    /** Освободить резервацию без отказа: гол прервали, житель не виноват. */
    public void release(NpcTask task) {
        if (isCurrent(task.getId())) {
            this.duty.reservedBy = null;
        }
    }

    /** Задача выполнена: створка уже переключена. */
    public void complete(NpcTask task) {
        if (isCurrent(task.getId())) {
            this.duty = null;
        }
    }

    /**
     * Исполнитель не смог дойти или закрыть: снять резервацию и отложить
     * повторное предложение на нарастающий cooldown.
     */
    public void markFailed(NpcTask task, long now) {
        if (!isCurrent(task.getId())) {
            return;
        }
        this.duty.reservedBy = null;
        this.duty.failures++;
        int cooldown = Math.min(CampTuning.CAMP_GATE_DUTY_COOLDOWN * this.duty.failures,
                CampTuning.CAMP_GATE_DUTY_MAX_COOLDOWN);
        this.duty.availableAt = now + cooldown;
    }

    /** Забыть состояние (удаление лагеря, остановка сервера). */
    public void clear() {
        this.duty = null;
        this.guardAvailable = false;
    }

    /**
     * Один проход по жителям лагеря: кто снаружи, есть ли свободный и есть ли
     * живой страж. Всё это нужно решению о задаче, поэтому считается вместе.
     */
    private static Scan scanResidents(ServerLevel level, CampRecord record) {
        BlockPos center = record.getCenter();
        int radius = record.getRadius();
        int reach = radius + CampTuning.CAMP_GATE_RETURN_REACH;
        AABB bounds = new AABB(
                center.getX() - reach, level.getMinBuildHeight(), center.getZ() - reach,
                center.getX() + reach + 1, level.getMaxBuildHeight(), center.getZ() + reach + 1);
        boolean outside = false;
        boolean eligible = false;
        boolean guard = false;
        for (BaseSurvivorEntity npc : level.getEntitiesOfClass(BaseSurvivorEntity.class, bounds)) {
            if (!record.getId().equals(npc.getCampId()) || !npc.isAlive()) {
                continue;
            }
            BlockPos pos = npc.blockPosition();
            // «Снаружи» — вне двора за забором, а не вне круга радиуса: житель
            // за стеной по кругу считался внутри, и калитка закрывалась у него
            // перед носом. Часовой на посту не считается идущим домой: пост
            // у ворот стоит за забором, вышка — у стены, и без этой поправки
            // калитка не закрылась бы всю ночь.
            if (!record.isInsideCourtyard(pos) && !atPost(record, pos)) {
                outside = true;
            }
            if (npc.getTarget() != null) {
                continue;
            }
            eligible = true;
            if (npc.getRole() == SurvivorRole.GUARDIAN) {
                guard = true;
            }
        }
        return new Scan(outside, eligible, guard);
    }

    /** Стоит ли житель на клетке поста (у калитки, на вышке, у стены). */
    private static boolean atPost(CampRecord record, BlockPos pos) {
        for (CampPost post : record.getPosts()) {
            BlockPos cell = post.getPos();
            int dx = cell.getX() - pos.getX();
            int dz = cell.getZ() - pos.getZ();
            if (dx * dx + dz * dz <= 1 && Math.abs(cell.getY() - pos.getY()) <= 2) {
                return true;
            }
        }
        return false;
    }

    /** Результат одного прохода по жителям лагеря. */
    private record Scan(boolean residentOutside, boolean eligibleResident, boolean guardAvailable) {
    }

    /** Выданная задача и её состояние. */
    private static final class Duty {

        private final NpcTask task;
        private final long startedAt;
        private long availableAt;
        private int failures;
        @Nullable
        private UUID reservedBy;
        private long reservedAt;

        private Duty(NpcTask task, long startedAt) {
            this.task = task;
            this.startedAt = startedAt;
            this.availableAt = startedAt;
        }
    }
}
