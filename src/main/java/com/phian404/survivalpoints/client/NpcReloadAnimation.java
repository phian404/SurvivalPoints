package com.phian404.survivalpoints.client;

import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Клиентское состояние процедурной анимации перезарядки стража.
 *
 * <p>Начало и окончание приходят из событий TACZ. Состояние оружия дополнительно
 * проверяется на клиентском тике, чтобы корректно завершать позу при отмене
 * перезарядки, для которой TACZ не отправляет обычное событие завершения.
 */
public final class NpcReloadAnimation {
    private static final int ENTER_TICKS = 8;
    private static final int EXIT_TICKS = 7;
    /** Страховка: клиентское состояние TaCZ для NPC может не прийти в «не перезаряжаюсь». */
    private static final int MAX_RELOAD_TICKS = 200;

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

    public static void finish(BaseGuardianEntity entity) {
        ReloadAnimation animation = ACTIVE.get(entity.getId());
        if (animation == null || !animation.entityUuid.equals(entity.getUUID())
                || animation.finishedAt >= 0L) {
            return;
        }
        animation.finishedAt = entity.level().getGameTime();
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

        return new Pose(enter * fade, elapsed);
    }

    public record Pose(float weight, float elapsedTicks) {
        private static final Pose NONE = new Pose(0.0F, 0.0F);
    }

    private static final class ReloadAnimation {
        private final UUID entityUuid;
        private final long startedAt;
        private long finishedAt;

        private ReloadAnimation(UUID entityUuid, long startedAt, long finishedAt) {
            this.entityUuid = entityUuid;
            this.startedAt = startedAt;
            this.finishedAt = finishedAt;
        }
    }
}
