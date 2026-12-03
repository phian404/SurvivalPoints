package com.phian404.survivalpoints.client.gun;

import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Клиентское состояние процедурной анимации перезарядки стража.
 *
 * <p>Начало и окончание приходят из событий TACZ. Состояние оружия дополнительно
 * проверяется на клиентском тике, чтобы корректно завершать позу при отмене
 * перезарядки, для которой TACZ не отправляет обычное событие завершения.
 *
 * <p>Модуль не зависит от типов оружейного мода: фаза передаётся как
 * {@link Phase}, а сопоставление с состоянием TACZ живёт в клиентском адаптере.
 */
public final class NpcReloadAnimation {
    private static final int ENTER_TICKS = 8;
    private static final int EXIT_TICKS = 7;
    /** Страховка: клиентское состояние TaCZ для NPC может не прийти в «не перезаряжаюсь». */
    private static final int MAX_RELOAD_TICKS = 200;
    /** Existing procedural timeline: feeding drives the magazine work, finishing drives the return. */
    private static final float FEEDING_POSE_TICKS = 31.0F;
    private static final float FINISHING_POSE_TICKS = 8.0F;

    private static final Map<Integer, ReloadAnimation> ACTIVE = new HashMap<>();

    private NpcReloadAnimation() {
    }

    public static void begin(BaseGuardianEntity entity) {
        if (!entity.level().isClientSide) {
            return;
        }
        ACTIVE.put(entity.getId(), new ReloadAnimation(
                entity.getUUID(), entity.level().getGameTime(), -1L));
    }

    /**
     * Samples the reload phase reported by the gun mod and its remaining duration.
     * The existing hand choreography is kept intact; only its 0..39 timeline
     * is mapped to the actual feeding and finishing phase durations.
     */
    public static void sample(BaseGuardianEntity entity, Phase phase) {
        ReloadAnimation animation = ACTIVE.get(entity.getId());
        if (animation == null || !animation.entityUuid.equals(entity.getUUID())
                || animation.finishedAt >= 0L || phase == null) {
            return;
        }

        long remainingMs = phase.remainingMs();
        if (remainingMs <= 0L) {
            return;
        }

        long now = entity.level().getGameTime();
        if (!Objects.equals(phase.key(), animation.lastPhaseKey)) {
            animation.lastPhaseKey = phase.key();
            animation.lastPhaseFinishing = phase.finishing();
            animation.phaseStartedAt = now;
            animation.phaseDurationMs = remainingMs;
        } else {
            // Countdown is a remaining duration. Adding observed elapsed time
            // reconstructs the phase's initial duration despite tick sampling.
            long phaseElapsedMs = Math.max(0L, now - animation.phaseStartedAt) * 50L;
            animation.phaseDurationMs = Math.max(animation.phaseDurationMs, remainingMs + phaseElapsedMs);
        }

        float progress = 1.0F - Mth.clamp(
                remainingMs / (float) Math.max(1L, animation.phaseDurationMs), 0.0F, 1.0F);
        float poseTicks = phase.finishing()
                ? FEEDING_POSE_TICKS + progress * FINISHING_POSE_TICKS
                : progress * FEEDING_POSE_TICKS;

        animation.hasTaCZTiming = true;
        animation.poseTicks = Math.max(animation.poseTicks, poseTicks);
        float phasePoseTicks = phase.finishing() ? FINISHING_POSE_TICKS : FEEDING_POSE_TICKS;
        animation.poseTicksPerTick = phasePoseTicks * 50.0F
                / Math.max(1L, animation.phaseDurationMs);
    }

    public static void finish(BaseGuardianEntity entity) {
        ReloadAnimation animation = ACTIVE.get(entity.getId());
        if (animation == null || !animation.entityUuid.equals(entity.getUUID())
                || animation.finishedAt >= 0L) {
            return;
        }
        animation.finishedAt = entity.level().getGameTime();
        // A normal TaCZ finishing phase represents the final return of the hand.
        if (animation.lastPhaseFinishing) {
            animation.hasTaCZTiming = true;
            animation.poseTicks = FEEDING_POSE_TICKS + FINISHING_POSE_TICKS;
            animation.poseTicksPerTick = 0.0F;
        }
    }

    /**
     * Выстрел доказывает, что перезарядки уже нет: снимаем позу сразу, не дожидаясь
     * клиентского состояния TaCZ, которое для NPC может залипнуть.
     */
    public static void interruptByShot(BaseGuardianEntity entity) {
        finish(entity);
    }

    /**
     * Проверяет только NPC, которые сейчас действительно перезаряжаются.
     * Predicate получает сущность, для которой TACZ сообщает состояние reload.
     */
    public static void tick(ClientLevel level, Predicate<BaseGuardianEntity> isReloading) {
        Iterator<Map.Entry<Integer, ReloadAnimation>> iterator = ACTIVE.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, ReloadAnimation> entry = iterator.next();
            Entity tracked = level.getEntity(entry.getKey());
            ReloadAnimation animation = entry.getValue();

            if (!(tracked instanceof BaseGuardianEntity guardian)
                    || !guardian.getUUID().equals(animation.entityUuid)
                    || guardian.isRemoved()) {
                iterator.remove();
                continue;
            }

            long elapsed = level.getGameTime() - animation.startedAt;
            // TACZ отправляет событие начала до синхронизации reload-state.
            // Небольшая задержка исключает ложное завершение на первом тике.
            if (animation.finishedAt < 0L && elapsed > 3L && !isReloading.test(guardian)) {
                animation.finishedAt = level.getGameTime();
            }
            // Страховка от залипания: клиентское состояние TaCZ для NPC может
            // остаться в «перезаряжаюсь» навсегда, и тогда руки висят внизу,
            // пока сервер уже стреляет. Снимаем позу по времени.
            if (animation.finishedAt < 0L && elapsed > MAX_RELOAD_TICKS) {
                animation.finishedAt = level.getGameTime();
            }
        }
    }

    public static void clear() {
        ACTIVE.clear();
    }

    public static Pose getPose(BaseGuardianEntity entity, float partialTick) {
        ReloadAnimation animation = ACTIVE.get(entity.getId());
        if (animation == null || !animation.entityUuid.equals(entity.getUUID())) {
            return Pose.NONE;
        }

        float elapsed = (float) (entity.level().getGameTime() - animation.startedAt) + partialTick;
        float enter = Mth.clamp(elapsed / ENTER_TICKS, 0.0F, 1.0F);
        float fade = 1.0F;

        if (animation.finishedAt >= 0L) {
            float sinceFinish = (float) (entity.level().getGameTime() - animation.finishedAt) + partialTick;
            fade = 1.0F - Mth.clamp(sinceFinish / EXIT_TICKS, 0.0F, 1.0F);
            if (fade <= 0.0F) {
                ACTIVE.remove(entity.getId());
                return Pose.NONE;
            }
        }

        float poseTicks = animation.hasTaCZTiming
                ? animation.poseTicks + (animation.finishedAt < 0L
                        ? Mth.clamp(partialTick, 0.0F, 1.0F) * animation.poseTicksPerTick : 0.0F)
                : elapsed;
        return new Pose(enter * fade, poseTicks);
    }

    public record Pose(float weight, float elapsedTicks) {
        private static final Pose NONE = new Pose(0.0F, 0.0F);
    }

    /**
     * Фаза перезарядки в терминах мода: имя фазы, признак докрутки и остаток
     * в миллисекундах. Типы оружейного мода в этот API не попадают.
     */
    public record Phase(String key, boolean finishing, long remainingMs) {
    }

    private static final class ReloadAnimation {
        private final UUID entityUuid;
        private final long startedAt;
        private long finishedAt;
        private String lastPhaseKey;
        private boolean lastPhaseFinishing;
        private long phaseStartedAt;
        private long phaseDurationMs;
        private boolean hasTaCZTiming;
        private float poseTicks;
        private float poseTicksPerTick;

        private ReloadAnimation(UUID entityUuid, long startedAt, long finishedAt) {
            this.entityUuid = entityUuid;
            this.startedAt = startedAt;
            this.finishedAt = finishedAt;
        }
    }
}
