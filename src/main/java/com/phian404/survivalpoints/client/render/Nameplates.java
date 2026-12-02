package com.phian404.survivalpoints.client.render;

import com.phian404.survivalpoints.entity.BaseSurvivorEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/** Общее правило показа имени над NPC: не дальше 16 блоков от игрока. */
public final class Nameplates {

    /**
     * Квадрат радиуса, в пределах которого рисуется имя NPC (16 блоков).
     *
     * <p>Проверка выполняется в {@code shouldShowName} рендерера, то есть на
     * клиенте и относительно локального игрока. Поэтому каждый игрок видит
     * имена по своему расстоянию, без серверной синхронизации и без тика на
     * каждую сущность.
     */
    private static final double NAME_VISIBLE_RADIUS_SQR = 16.0 * 16.0;

    /**
     * Общее условие показа имени: ванильные правила плюс дистанция до игрока.
     *
     * <p>{@code super.shouldShowName} сохраняет штатные условия (имя задано,
     * {@code CustomNameVisible} включён, подсказка по прицелу), а расстояние
     * только сужает их.
     */
    static boolean withinRange(BaseSurvivorEntity entity) {
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null && entity.distanceToSqr(player) <= NAME_VISIBLE_RADIUS_SQR;
    }

    private Nameplates() {
    }
}
