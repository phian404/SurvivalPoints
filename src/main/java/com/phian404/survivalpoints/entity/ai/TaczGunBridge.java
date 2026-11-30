package com.phian404.survivalpoints.entity.ai;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAmmoBox;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.entity.shooter.ShooterDataHolder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Direct TaCZ API adapter. This class must only be resolved after the facade
 * has confirmed that the optional TaCZ mod is loaded.
 */
final class TaczGunBridge {
    private static final Map<LivingEntity, String> LAST_RESULT = new WeakHashMap<>();

    private TaczGunBridge() {
    }

    static boolean isGun(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof IGun;
    }

    static boolean isAmmo(ItemStack stack) {
        return !stack.isEmpty() && (stack.getItem() instanceof IAmmo || stack.getItem() instanceof IAmmoBox);
    }

    static void setAiming(LivingEntity entity, boolean aiming) {
        IGunOperator.fromLivingEntity(entity).aim(aiming);
    }

    static String lastResult(LivingEntity shooter) {
        return LAST_RESULT.get(shooter);
    }

    static String describe(LivingEntity shooter) {
        ItemStack hand = shooter.getMainHandItem();
        if (!isGun(hand)) {
            return "в руке не ствол";
        }
        IGun gun = (IGun) hand.getItem();
        ResourceLocation gunId = gun.getGunId(hand);
        ResourceLocation wanted = TimelessAPI.getCommonGunIndex(gunId)
                .map(index -> index.getGunData().getAmmoId())
                .orElse(null);
        StringBuilder line = new StringBuilder();
        line.append("ствол=").append(gunId)
                .append(" нужен=").append(wanted)
                .append(" магазин=").append(gun.getCurrentAmmoCount(hand))
                .append(" в_стволе=").append(gun.hasBulletInBarrel(hand))
                .append(" из_инвентаря=").append(gun.useInventoryAmmo(hand));
        shooter.getCapability(ForgeCapabilities.ITEM_HANDLER, null)
                .ifPresent(handler -> appendAmmoSlots(line, gun, hand, handler));
        return line.toString();
    }

    private static void appendAmmoSlots(StringBuilder line, IGun gun, ItemStack hand, IItemHandler handler) {
        line.append(" | слоты:");
        boolean any = false;
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack stack = handler.getStackInSlot(slot);
            if (!isAmmo(stack)) {
                continue;
            }
            any = true;
            line.append(" [").append(slot).append(']').append(stack.getCount())
                    .append(' ').append(stack.getItem())
                    .append(" x").append(ammoIdOf(stack))
                    .append(matches(gun, hand, stack) ? " ПОДХОДИТ" : " не_тот_калибр");
        }
        if (!any) {
            line.append(" нет патронов TACZ");
        }
    }

    private static String ammoIdOf(ItemStack stack) {
        if (stack.getItem() instanceof IAmmo ammo) {
            return String.valueOf(ammo.getAmmoId(stack));
        }
        if (stack.getItem() instanceof IAmmoBox box) {
            return String.valueOf(box.getAmmoId(stack));
        }
        return "?";
    }

    private static boolean matches(IGun gun, ItemStack hand, ItemStack stack) {
        if (stack.getItem() instanceof IAmmo ammo) {
            return ammo.isAmmoOfGun(hand, stack);
        }
        if (stack.getItem() instanceof IAmmoBox box) {
            return box.isAmmoBoxOfGun(hand, stack);
        }
        return false;
    }

    private static boolean needsDraw(IGunOperator operator) {
        ShooterDataHolder data = operator.getDataHolder();
        return data.currentGunItem == null || data.currentGunId == null || data.gunScriptFailed;
    }

    static NpcGuns.FireOutcome fire(LivingEntity shooter, LivingEntity target) {
        double dx = target.getX() - shooter.getX();
        double dz = target.getZ() - shooter.getZ();
        double dy = target.getEyeY() - shooter.getEyeY();
        float yaw = (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
        float pitch = (float) (-(Mth.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * (180.0D / Math.PI)));
        IGunOperator operator = IGunOperator.fromLivingEntity(shooter);
        if (isGun(shooter.getMainHandItem()) && needsDraw(operator)) {
            operator.draw(shooter::getMainHandItem);
            return NpcGuns.FireOutcome.WAIT;
        }
        ShootResult result = operator.shoot(() -> pitch, () -> yaw);
        LAST_RESULT.put(shooter, result.name());
        return switch (result) {
            case SUCCESS -> NpcGuns.FireOutcome.FIRED;
            case NO_AMMO -> NpcGuns.FireOutcome.NEEDS_RELOAD;
            case NOT_DRAW -> {
                operator.draw(shooter::getMainHandItem);
                yield NpcGuns.FireOutcome.WAIT;
            }
            case NEED_BOLT -> {
                operator.bolt();
                yield NpcGuns.FireOutcome.WAIT;
            }
            case COOL_DOWN, IS_RELOADING, IS_DRAWING, IS_BOLTING, IS_SPRINTING, IS_MELEE,
                 OVERHEATED, FORGE_EVENT_CANCEL, NETWORK_FAIL -> NpcGuns.FireOutcome.WAIT;
            default -> NpcGuns.FireOutcome.FAILED;
        };
    }

    static void reload(LivingEntity entity) {
        IGunOperator.fromLivingEntity(entity).reload();
    }
}
