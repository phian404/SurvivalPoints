package com.phian404.survivalpoints.client;

import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.item.ItemStack;

/**
 * Общий интерфейс анимационного backend'а стража. Реализации:
 * {@link PlayerAnimatorBackend} (клипы TaCZ/PlayerAnimator) и
 * {@link NativeGuardianBackend} (pass-through к модельному конвейеру).
 *
 * <p>Типы PlayerAnimator не пересекают эту границу: они остаются только
 * внутри PlayerAnimator-backend'а и загрузчика клипов.
 */
interface GuardianAnimationBackend {

    /**
     * Накладывает анимацию на уже рассчитанную ванильную/TaCZ позу модели.
     * Возвращает true, когда backend менял позу и модель должна обновить
     * зависимые части (оверлей скина на голове).
     */
    boolean apply(BaseGuardianEntity entity, HumanoidModel<?> model, float partialTick,
            GuardianPoseInputs inputs);

    /** Тик анимации: проигрывание слоёв и сопровождение сущностей. */
    default void tick(ClientLevel level) {
    }

    /** Начало перезарядки. Возвращает true, если action-клип запущен. */
    default boolean beginReload(BaseGuardianEntity entity, ItemStack gunStack) {
        return false;
    }

    /** Конец перезарядки. */
    default void finishReload(BaseGuardianEntity entity) {
    }

    /**
     * True, когда руки на перезарядке ведёт клип: процедурный оверлей уступает.
     *
     * <p>По умолчанию false — native-режим и оружие без клипа перезарядки
     * остаются на процедурной позе.
     */
    default boolean reloadClipOwnsArms(BaseGuardianEntity entity) {
        return false;
    }

    /** Выстрел. */
    default void shot(BaseGuardianEntity entity, ItemStack gunStack) {
    }

    /** Ближний удар. */
    default void melee(BaseGuardianEntity entity, ItemStack gunStack) {
    }

    /** Забывает одну сущность (сброс её состояний). */
    default void forget(BaseGuardianEntity entity) {
    }

    /** Сброс всех состояний (перезагрузка ресурсов, выход из мира). */
    default void resetAll() {
    }
}
