package com.phian404.survivalpoints.entity.ai;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;

/**
 * Optional bridge to TaCZ.
 *
 * <p>This facade deliberately contains no TaCZ types in its signatures or
 * fields. The direct API adapter is resolved only after ModList confirms that
 * TaCZ is present, so SurvivalPoints can load without TaCZ installed.
 */
public final class NpcGuns {
    private static final String MOD_ID = "tacz";

    private NpcGuns() {
    }

    public static boolean isLoaded() {
        return ModList.get().isLoaded(MOD_ID);
    }

    public static boolean isGun(ItemStack stack) {
        if (!isLoaded() || stack.isEmpty()) {
            return false;
        }
        try {
            return TaczGunBridge.isGun(stack);
        } catch (LinkageError absentOrIncompatibleMod) {
            return false;
        }
    }

    public static boolean isAmmo(ItemStack stack) {
        if (!isLoaded() || stack.isEmpty()) {
            return false;
        }
        try {
            return TaczGunBridge.isAmmo(stack);
        } catch (LinkageError absentOrIncompatibleMod) {
            return false;
        }
    }

    public static void setAiming(LivingEntity entity, boolean aiming) {
        if (!isLoaded()) {
            return;
        }
        try {
            TaczGunBridge.setAiming(entity, aiming);
        } catch (LinkageError absentOrIncompatibleMod) {
            // Without TaCZ there is no gun aiming state to update.
        }
    }

    /** Last TaCZ shoot result name, or null if no result is available. */
    public static String lastResult(LivingEntity shooter) {
        if (!isLoaded()) {
            return null;
        }
        try {
            return TaczGunBridge.lastResult(shooter);
        } catch (LinkageError absentOrIncompatibleMod) {
            return null;
        }
    }

    public static String describe(LivingEntity shooter) {
        if (!isLoaded()) {
            return "TACZ не загружен";
        }
        try {
            return TaczGunBridge.describe(shooter);
        } catch (LinkageError absentOrIncompatibleMod) {
            return "TACZ не отвечает";
        }
    }

    public enum FireOutcome {
        FIRED,
        NEEDS_RELOAD,
        WAIT,
        FAILED
    }

    public static FireOutcome fire(LivingEntity shooter, LivingEntity target) {
        if (!isLoaded()) {
            return FireOutcome.FAILED;
        }
        try {
            return TaczGunBridge.fire(shooter, target);
        } catch (LinkageError absentOrIncompatibleMod) {
            return FireOutcome.FAILED;
        }
    }

    public static void reload(LivingEntity entity) {
        if (!isLoaded()) {
            return;
        }
        try {
            TaczGunBridge.reload(entity);
        } catch (LinkageError absentOrIncompatibleMod) {
            // Without TaCZ there is nothing to reload.
        }
    }
}
