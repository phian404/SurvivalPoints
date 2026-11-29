package com.phian404.survivalpoints.entity.ai;

import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAmmoBox;
import com.tacz.guns.api.item.IGun;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;

/**
 * Мост к API оружия TACZ.
 *
 * <p>TACZ подключён только на компиляцию и не обязателен для сервера: в
 * GameTest и в сборке без мода его классов нет. Поэтому каждый метод сначала
 * проверяет {@link #isLoaded()}, а ссылки на классы TACZ обёрнуты в перехват
 * {@link LinkageError} — без мода такой вызов просто отвечает «не оружие»
 * вместо падения с {@code NoClassDefFoundError}.
 */
public final class NpcGuns {

    private static final String MOD_ID = "tacz";

    private NpcGuns() {
    }

    public static boolean isLoaded() {
        return ModList.get().isLoaded(MOD_ID);
    }

    /** Оружие TACZ ли это: обвесы, патроны и прочее снаряжение дают false. */
    public static boolean isGun(ItemStack stack) {
        if (!isLoaded() || stack.isEmpty()) {
            return false;
        }
        try {
            return stack.getItem() instanceof IGun;
        } catch (LinkageError absentMod) {
            return false;
        }
    }

    /** Патроны TACZ (в том числе креативная коробка) ли это. */
    public static boolean isAmmo(ItemStack stack) {
        if (!isLoaded() || stack.isEmpty()) {
            return false;
        }
        try {
            return stack.getItem() instanceof IAmmo || stack.getItem() instanceof IAmmoBox;
        } catch (LinkageError absentMod) {
            return false;
        }
    }

    /**
     * Сообщает TACZ, что сущность прицелилась или опустила оружие.
     *
     * <p>Состояние серверное, клиентам его синхронизирует сам мод.
     */
    public static void setAiming(LivingEntity entity, boolean aiming) {
        if (!isLoaded()) {
            return;
        }
        try {
            IGunOperator.fromLivingEntity(entity).aim(aiming);
        } catch (LinkageError absentMod) {
            // Без TACZ прицеливаться нечем: поза остаётся нашей.
        }
    }

    /** Что делать после попытки выстрела; решает вызывающая сторона. */
    public enum FireOutcome {
        /** Выстрел состоялся. */
        FIRED,
        /** Магазин пуст: пора перезаряжаться. */
        NEEDS_RELOAD,
        /** Мод занят (кулдаун, перезарядка, досылание) — просто подождать. */
        WAIT,
        /** Оружие не отвечает: не наш случай. */
        FAILED
    }

    /**
     * Стреляет из оружия в руке по направлению на цель.
     *
     * <p>Углы считаем сами: TACZ ждёт направление выстрела, а не «в цель».
     * Первый выстрел после смены оружия мод может отклонить как {@code NOT_DRAW} —
     * тогда просим мод «достать» оружие и повторяем на следующем тике.
     */
    public static FireOutcome fire(LivingEntity shooter, LivingEntity target) {
        if (!isLoaded()) {
            return FireOutcome.FAILED;
        }
        double dx = target.getX() - shooter.getX();
        double dz = target.getZ() - shooter.getZ();
        double dy = target.getEyeY() - shooter.getEyeY();
        float yaw = (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
        float pitch = (float) (-(Mth.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * (180.0D / Math.PI)));
        try {
            IGunOperator operator = IGunOperator.fromLivingEntity(shooter);
            ShootResult result = operator.shoot(() -> pitch, () -> yaw);
            return switch (result) {
                case SUCCESS -> FireOutcome.FIRED;
                case NO_AMMO -> FireOutcome.NEEDS_RELOAD;
                case NOT_DRAW -> {
                    operator.draw(shooter::getMainHandItem);
                    yield FireOutcome.WAIT;
                }
                case NEED_BOLT -> {
                    // Ручной затвор: мод ждёт от стрелка досылания патрона.
                    // Без bolt() такая винтовка не выстрелит никогда.
                    operator.bolt();
                    yield FireOutcome.WAIT;
                }
                case COOL_DOWN, IS_RELOADING, IS_DRAWING, IS_BOLTING, IS_SPRINTING, IS_MELEE,
                     OVERHEATED, FORGE_EVENT_CANCEL, NETWORK_FAIL -> FireOutcome.WAIT;
                default -> FireOutcome.FAILED;
            };
        } catch (LinkageError absentMod) {
            return FireOutcome.FAILED;
        }
    }

    /** Начинает перезарядку; повторные вызовы мод отсекает сам. */
    public static void reload(LivingEntity entity) {
        if (!isLoaded()) {
            return;
        }
        try {
            IGunOperator.fromLivingEntity(entity).reload();
        } catch (LinkageError absentMod) {
            // Без TACZ перезаряжать нечего.
        }
    }
}
