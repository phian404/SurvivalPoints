package com.phian404.survivalpoints.compat.tacz;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.entity.ReloadState;
import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAmmoBox;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.entity.shooter.ShooterDataHolder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;

/**
 * Единственное место серверного слоя, которое знает классы TaCZ.
 *
 * <p>Здесь собраны сырые операции поверх API: снять состояние оператора,
 * проверить патроны, выстрелить. Правила поведения NPC (когда целиться,
 * когда перезаряжаться, что ждать после выстрела) остаются в
 * {@code entity/ai/NpcGuns} — он вызывает этот фасад и не импортирует
 * {@code com.tacz.*} напрямую.
 *
 * <p>Каждый метод отвечает «мягко», если TaCZ отсутствует: вызывающий код
 * уже не проверяет {@code isLoaded()}, поэтому здесь проверки не дублируются
 * — доступ к классам мода просто перехватывается как {@link LinkageError}.
 */
final class TaCzRaw {

    private TaCzRaw() {
    }

    static boolean isGunItem(ItemStack stack) {
        return stack.getItem() instanceof IGun;
    }

    static ItemStack reward(String path, int count) {
        ResourceLocation id = new ResourceLocation("tacz", path);
        if (com.tacz.guns.api.TimelessAPI.getCommonAmmoIndex(id).isEmpty()) return ItemStack.EMPTY;
        ItemStack stack = com.tacz.guns.api.item.builder.AmmoItemBuilder.create().setId(id).setCount(count).build();
        return stack.getItem() instanceof IAmmo ammo && id.equals(ammo.getAmmoId(stack))
                && stack.getCount() == count ? stack : ItemStack.EMPTY;
    }

    static boolean isAmmoItem(ItemStack stack) {
        return stack.getItem() instanceof IAmmo || stack.getItem() instanceof IAmmoBox;
    }

    static void aim(LivingEntity entity, boolean aiming) {
        IGunOperator.fromLivingEntity(entity).aim(aiming);
    }

    static boolean synIsAiming(LivingEntity entity) {
        return IGunOperator.fromLivingEntity(entity).getSynIsAiming();
    }

    static boolean synIsBolting(LivingEntity entity) {
        return IGunOperator.fromLivingEntity(entity).getSynIsBolting();
    }

    static boolean synIsReloading(LivingEntity entity) {
        ReloadState state = IGunOperator.fromLivingEntity(entity).getSynReloadState();
        return state != null && state.getStateType().isReloading();
    }

    static long synDrawCoolDown(LivingEntity entity) {
        return IGunOperator.fromLivingEntity(entity).getSynDrawCoolDown();
    }

    static void prepareDraw(LivingEntity entity) {
        IGunOperator operator = IGunOperator.fromLivingEntity(entity);
        if (needsDraw(operator)) {
            operator.draw(entity::getMainHandItem);
        }
    }

    static boolean prepareForReload(LivingEntity entity) {
        IGunOperator operator = IGunOperator.fromLivingEntity(entity);
        if (needsDraw(operator)) {
            operator.draw(entity::getMainHandItem);
            return false;
        }
        return true;
    }

    static void reload(LivingEntity entity) {
        IGunOperator.fromLivingEntity(entity).reload();
    }

    static boolean isDrawn(LivingEntity entity) {
        return !needsDraw(IGunOperator.fromLivingEntity(entity));
    }

    static ShootOutcome shoot(LivingEntity shooter, float pitch, float yaw) {
        ShootResult result = IGunOperator.fromLivingEntity(shooter).shoot(() -> pitch, () -> yaw);
        return toOutcome(result);
    }

    /**
     * Сопоставление вариантов TaCZ с собственным результатом.
     *
     * <p>Список вариантов перечислен явно и без {@code default}: если мод
     * переименует, уберёт или добавит вариант, сломается компиляция этого
     * места, и решение придётся принять осознанно — поведение стрельбы от
     * обновления мода молча не изменится.
     */
    private static ShootOutcome toOutcome(ShootResult result) {
        if (result == null) {
            return ShootOutcome.FAILED;
        }
        return switch (result) {
            case SUCCESS -> ShootOutcome.FIRED;
            case NO_AMMO -> ShootOutcome.NO_AMMO;
            case NOT_DRAW -> ShootOutcome.NOT_DRAWN;
            case NEED_BOLT -> ShootOutcome.NEEDS_BOLT;
            // Оружия нет или мод его не узнал: повтор ничего не изменит.
            case NOT_GUN, ID_NOT_EXIST, UNKNOWN_FAIL -> ShootOutcome.FAILED;
            // Временные состояния мода: через тик-другой попробуем снова.
            case COOL_DOWN, IS_RELOADING, IS_DRAWING, IS_BOLTING, IS_SPRINTING, IS_MELEE,
                 OVERHEATED, FORGE_EVENT_CANCEL, NETWORK_FAIL -> ShootOutcome.BUSY;
        };
    }

    static void draw(LivingEntity shooter) {
        IGunOperator.fromLivingEntity(shooter).draw(shooter::getMainHandItem);
    }

    static void bolt(LivingEntity shooter) {
        IGunOperator.fromLivingEntity(shooter).bolt();
    }

    static int currentAmmoCount(ItemStack hand) {
        return ((IGun) hand.getItem()).getCurrentAmmoCount(hand);
    }

    static boolean hasBulletInBarrel(ItemStack hand) {
        return ((IGun) hand.getItem()).hasBulletInBarrel(hand);
    }

    static boolean usesInventoryAmmo(ItemStack hand) {
        return ((IGun) hand.getItem()).useInventoryAmmo(hand);
    }

    static ResourceLocation gunId(ItemStack hand) {
        return ((IGun) hand.getItem()).getGunId(hand);
    }

    static ResourceLocation wantedAmmoId(ResourceLocation gunId) {
        return TimelessAPI.getCommonGunIndex(gunId)
                .map(index -> index.getGunData().getAmmoId())
                .orElse(null);
    }

    static boolean inventoryHasCompatibleAmmo(LivingEntity entity, ItemStack hand) {
        IGun gun = (IGun) hand.getItem();
        boolean[] found = {false};
        entity.getCapability(ForgeCapabilities.ITEM_HANDLER, null).ifPresent(handler -> {
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                if (matches(hand, handler.getStackInSlot(slot))) {
                    found[0] = true;
                    break;
                }
            }
        });
        return found[0];
    }

    static String describeAmmoSlots(ItemStack hand) {
        IGun gun = (IGun) hand.getItem();
        StringBuilder line = new StringBuilder();
        line.append(" магазин=").append(gun.getCurrentAmmoCount(hand))
                .append(" в_стволе=").append(gun.hasBulletInBarrel(hand))
                .append(" из_инвентаря=").append(gun.useInventoryAmmo(hand));
        return line.toString();
    }

    static void appendAmmoSlots(StringBuilder line, ItemStack hand, IItemHandler handler) {
        IGun gun = (IGun) hand.getItem();
        line.append(" | слоты:");
        boolean any = false;
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack stack = handler.getStackInSlot(slot);
            if (!isAmmoItem(stack)) {
                continue;
            }
            any = true;
            line.append(" [").append(slot).append(']').append(stack.getCount())
                    .append(' ').append(stack.getItem())
                    .append(" x").append(ammoIdOf(stack))
                    .append(matches(hand, stack) ? " ПОДХОДИТ" : " не_тот_калибр");
        }
        if (!any) {
            line.append(" нет патронов TACZ");
        }
    }

    static GunInterop.OperatorSnapshot snapshot(LivingEntity shooter) {
        IGunOperator operator = IGunOperator.fromLivingEntity(shooter);
        ShooterDataHolder data = operator.getDataHolder();
        ItemStack currentGun = data.currentGunItem == null ? ItemStack.EMPTY : data.currentGunItem.get();
        ItemStack hand = shooter.getMainHandItem();
        String handGunId = hand.getItem() instanceof IGun ? String.valueOf(gunId(hand)) : "-";
        ReloadState reload = operator.getSynReloadState();
        String reloadType = reload == null || reload.getStateType() == null
                ? "null"
                : reload.getStateType().name();
        return new GunInterop.OperatorSnapshot(
                operator.getSynShootCoolDown(),
                operator.getSynDrawCoolDown(),
                reloadType,
                operator.getSynIsBolting(),
                operator.getSynIsAiming(),
                operator.getSynAimingProgress(),
                operator.getSynSprintTime(),
                currentGun,
                data.currentGunId,
                handGunId,
                data.gunScriptFailed,
                data.baseTimestamp,
                data.shootTimestamp,
                data.lastShootTimestamp,
                data.reloadTimestamp,
                data.drawTimestamp);
    }

    static ItemStack liveGunItem(ShooterDataHolder data) {
        return data.currentGunItem == null ? ItemStack.EMPTY : data.currentGunItem.get();
    }

    static ShooterDataHolder dataHolder(LivingEntity entity) {
        return IGunOperator.fromLivingEntity(entity).getDataHolder();
    }

    static boolean needsDraw(IGunOperator operator) {
        ShooterDataHolder data = operator.getDataHolder();
        return data.currentGunItem == null || data.currentGunId == null || data.gunScriptFailed;
    }

    static String ammoIdOf(ItemStack stack) {
        if (stack.getItem() instanceof IAmmo ammo) {
            return String.valueOf(ammo.getAmmoId(stack));
        }
        if (stack.getItem() instanceof IAmmoBox box) {
            return String.valueOf(box.getAmmoId(stack));
        }
        return "?";
    }

    private static boolean matches(ItemStack hand, ItemStack stack) {
        if (stack.getItem() instanceof IAmmo ammo) {
            return ammo.isAmmoOfGun(hand, stack);
        }
        if (stack.getItem() instanceof IAmmoBox box) {
            return box.isAmmoBoxOfGun(hand, stack);
        }
        return false;
    }
}
