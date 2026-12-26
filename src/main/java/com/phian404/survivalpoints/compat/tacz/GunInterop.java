package com.phian404.survivalpoints.compat.tacz;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * Фасад TaCZ для серверного слоя.
 *
 * <p>Единственный серверный класс с прямым доступом к классам TaCZ —
 * пакет {@code compat.tacz}. Правила поведения NPC (когда целиться,
 * когда перезаряжаться, что значит ответ мода) живут в
 * {@code entity/ai/NpcGuns}; этот фасад только безопасно дотягивается
 * до API и отвечает нейтрально, если мод не загружен.
 *
 * <p>Каждый метод начинается с проверки {@link #LOADED}: без мода классы
 * TaCZ не загружаются вовсе, поэтому {@link LinkageError} не создаётся на
 * штатном пути. Перехват остаётся вторым рубежом — на случай, если мод
 * загрузился частично.
 */
public final class GunInterop {

    private static final boolean LOADED = net.minecraftforge.fml.ModList.get().isLoaded("tacz");

    /** Загружен ли TaCZ в этом окружении (GameTest и сервер без мода — нет). */
    public static ItemStack reward(String path, int count) {
        if (!LOADED) return ItemStack.EMPTY;
        try {
            return TaCzRaw.reward(path, count);
        } catch (LinkageError | RuntimeException unavailable) {
            return ItemStack.EMPTY;
        }
    }

    public static boolean isLoaded() {
        return LOADED;
    }

    /** Оружие TaCZ ли это: обвесы, патроны и прочее снаряжение дают false. */
    public static boolean isGun(net.minecraft.world.item.ItemStack stack) {
        if (!LOADED || stack.isEmpty()) {
            return false;
        }
        try {
            return TaCzRaw.isGunItem(stack);
        } catch (LinkageError absentMod) {
            return false;
        }
    }

    /** Патроны TaCZ (в том числе креативная коробка) ли это. */
    public static boolean isAmmo(net.minecraft.world.item.ItemStack stack) {
        if (!LOADED || stack.isEmpty()) {
            return false;
        }
        try {
            return TaCzRaw.isAmmoItem(stack);
        } catch (LinkageError absentMod) {
            return false;
        }
    }

    /** Сообщает TaCZ, что сущность прицелилась или опустила оружие. */
    public static void setAiming(LivingEntity entity, boolean aiming) {
        if (!LOADED) {
            return;
        }
        try {
            TaCzRaw.aim(entity, aiming);
        } catch (LinkageError absentMod) {
            // Без TaCZ прицеливаться нечем.
        }
    }

    /** Фактическое состояние прицеливания, которое TaCZ синхронизирует клиентам. */
    public static boolean isAiming(LivingEntity entity) {
        if (!LOADED) {
            return false;
        }
        try {
            return TaCzRaw.synIsAiming(entity);
        } catch (LinkageError absentMod) {
            return false;
        }
    }

    /** Идёт ли сейчас досылание/ручное взведение по состоянию TaCZ. */
    public static boolean isBolting(LivingEntity entity) {
        if (!LOADED) {
            return false;
        }
        try {
            return TaCzRaw.synIsBolting(entity);
        } catch (LinkageError absentMod) {
            return false;
        }
    }

    /** Идёт ли перезарядка по состоянию TaCZ. */
    public static boolean isReloading(LivingEntity entity) {
        if (!LOADED) {
            return false;
        }
        try {
            return TaCzRaw.synIsReloading(entity);
        } catch (LinkageError absentMod) {
            return false;
        }
    }

    /** Идёт ли показ оружия (draw-кулдаун больше нуля). */
    public static boolean isDrawing(LivingEntity entity) {
        if (!LOADED) {
            return false;
        }
        try {
            return TaCzRaw.synDrawCoolDown(entity) > 0;
        } catch (LinkageError absentMod) {
            return false;
        }
    }

    /** Показывает оружие в руке без выстрела; повторные вызовы мод отсекает сам. */
    public static void prepareDraw(LivingEntity entity) {
        if (!LOADED) {
            return;
        }
        try {
            TaCzRaw.prepareDraw(entity);
        } catch (LinkageError absentMod) {
            // Без TaCZ показывать нечего.
        }
    }

    /**
     * Гарантирует, что TaCZ уже распознал оружие перед запросом перезарядки.
     * Первый вызов может только выполнить draw; в таком случае вернёт false,
     * чтобы вызывающая сторона повторила reload на следующем тике.
     */
    public static boolean prepareForReload(LivingEntity entity) {
        if (!LOADED) {
            return false;
        }
        try {
            return TaCzRaw.prepareForReload(entity);
        } catch (LinkageError absentMod) {
            return false;
        }
    }

    /** Начинает перезарядку; повторные вызовы мод отсекает сам. */
    public static void reload(LivingEntity entity) {
        if (!LOADED) {
            return;
        }
        try {
            TaCzRaw.reload(entity);
        } catch (LinkageError absentMod) {
            // Без TaCZ перезаряжать нечего.
        }
    }

    /** Оружие готово к стрельбе: мод уже знает, из чего стреляют. */
    public static boolean isDrawn(LivingEntity entity) {
        if (!LOADED) {
            return true;
        }
        try {
            return TaCzRaw.isDrawn(entity);
        } catch (LinkageError absentMod) {
            return true;
        }
    }

    /** Есть ли патрон в магазине или в патроннике. */
    public static boolean hasChamberedOrLoaded(net.minecraft.world.item.ItemStack hand) {
        if (!LOADED) {
            return false;
        }
        try {
            return TaCzRaw.currentAmmoCount(hand) > 0 || TaCzRaw.hasBulletInBarrel(hand);
        } catch (LinkageError absentMod) {
            return false;
        }
    }

    /** Использует ли оружие патроны из инвентаря. */
    public static boolean usesInventoryAmmo(net.minecraft.world.item.ItemStack hand) {
        if (!LOADED) {
            return false;
        }
        try {
            return TaCzRaw.usesInventoryAmmo(hand);
        } catch (LinkageError absentMod) {
            return false;
        }
    }

    /** Есть ли в инвентаре патроны, совместимые с оружием в руке. */
    public static boolean inventoryHasCompatibleAmmo(LivingEntity entity,
                                                     net.minecraft.world.item.ItemStack hand) {
        if (!LOADED) {
            return false;
        }
        try {
            return TaCzRaw.inventoryHasCompatibleAmmo(entity, hand);
        } catch (LinkageError absentMod) {
            return false;
        }
    }

    /**
     * Стреляет и возвращает ответ мода в собственном типе.
     *
     * <p>Сопоставление {@code ShootResult} с {@link ShootOutcome} делает
     * {@link TaCzRaw}; наружу сырой enum мода не выходит.
     */
    public static ShootOutcome fireOnce(LivingEntity shooter, float pitch, float yaw) {
        if (!LOADED) {
            return ShootOutcome.FAILED;
        }
        try {
            return TaCzRaw.shoot(shooter, pitch, yaw);
        } catch (LinkageError absentMod) {
            return ShootOutcome.FAILED;
        }
    }

    /** Показ оружия перед выстрелом. */
    public static void draw(LivingEntity shooter) {
        if (!LOADED) {
            return;
        }
        try {
            TaCzRaw.draw(shooter);
        } catch (LinkageError absentMod) {
            // Нечего показывать.
        }
    }

    /** Досылание патрона для болтовых винтовок. */
    public static void bolt(LivingEntity shooter) {
        if (!LOADED) {
            return;
        }
        try {
            TaCzRaw.bolt(shooter);
        } catch (LinkageError absentMod) {
            // Нечего досылать.
        }
    }

    /** Идентификатор ствола в руке или {@code null}. */
    public static net.minecraft.resources.ResourceLocation gunId(net.minecraft.world.item.ItemStack hand) {
        if (!LOADED) {
            return null;
        }
        try {
            return TaCzRaw.gunId(hand);
        } catch (LinkageError absentMod) {
            return null;
        }
    }

    /** Какой калибр требует этот ствол, или {@code null}. */
    public static net.minecraft.resources.ResourceLocation wantedAmmoId(
            net.minecraft.resources.ResourceLocation gunId) {
        if (!LOADED) {
            return null;
        }
        try {
            return TaCzRaw.wantedAmmoId(gunId);
        } catch (LinkageError absentMod) {
            return null;
        }
    }

    /** Краткая строка «магазин/патронник/инвентарь» для диагностики. */
    public static String describeAmmoState(net.minecraft.world.item.ItemStack hand) {
        if (!LOADED) {
            return "";
        }
        try {
            return TaCzRaw.describeAmmoSlots(hand);
        } catch (LinkageError absentMod) {
            return "";
        }
    }

    /** Дописывает разбор слотов инвентаря с вердиктом по калибру. */
    public static void appendAmmoSlots(StringBuilder line,
                                       net.minecraft.world.item.ItemStack hand,
                                       LivingEntity owner) {
        if (!LOADED) {
            return;
        }
        try {
            owner.getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER, null)
                    .ifPresent(handler -> TaCzRaw.appendAmmoSlots(line, hand, handler));
        } catch (LinkageError absentMod) {
            // Нет TaCZ — нет и слотов.
        }
    }

    /**
     * Снимок внутренних и синхронизированных состояний TaCZ — только для
     * диагностики; ничего не меняет.
     *
     * <p>{@code reloadType} — имя типа перезарядки, уже приведённое к строке
     * внутри {@code compat}: наружу не выходит ни {@code ReloadState}, ни его
     * {@code toString()}.
     */
    public record OperatorSnapshot(Long shootCoolDown, Long drawCoolDown, String reloadType,
                                   boolean bolting, boolean aiming, float aimProgress,
                                   float sprintTime, net.minecraft.world.item.ItemStack currentGun,
                                   net.minecraft.resources.ResourceLocation currentGunId, String handGunId,
                                   boolean scriptFailed, Long baseTs, Long shootTs,
                                   Long lastShootTs, Long reloadTs, Long drawTs) {
    }

    public static OperatorSnapshot snapshot(LivingEntity shooter) {
        if (!LOADED) {
            return null;
        }
        try {
            return TaCzRaw.snapshot(shooter);
        } catch (LinkageError absentMod) {
            return null;
        }
    }

    /** Идентификатор ствола, известный модификации, или {@code null}. */
    public static net.minecraft.resources.ResourceLocation currentGunId(LivingEntity shooter) {
        if (!LOADED) {
            return null;
        }
        try {
            return TaCzRaw.dataHolder(shooter).currentGunId;
        } catch (LinkageError absentMod) {
            return null;
        }
    }

    /** Сломался ли скрипт ствола, известного модификации. */
    public static boolean gunScriptFailed(LivingEntity shooter) {
        if (!LOADED) {
            return true;
        }
        try {
            return TaCzRaw.dataHolder(shooter).gunScriptFailed;
        } catch (LinkageError absentMod) {
            return true;
        }
    }

    /** Пуста ли ссылка на ствол, известный модификации. */
    public static boolean currentGunMissing(LivingEntity shooter) {
        if (!LOADED) {
            return true;
        }
        try {
            return TaCzRaw.liveGunItem(TaCzRaw.dataHolder(shooter)).isEmpty();
        } catch (LinkageError absentMod) {
            return true;
        }
    }

    private GunInterop() {
    }
}
