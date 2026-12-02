package com.phian404.survivalpoints.entity.ai;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.entity.ReloadState;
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
import net.minecraftforge.fml.ModList;
import net.minecraftforge.items.IItemHandler;

import java.util.Map;
import java.util.WeakHashMap;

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

    /** Последний ответ TACZ на попытку выстрела — только для трассировки. */
    private static final Map<LivingEntity, ShootResult> LAST_RESULT = new WeakHashMap<>();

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

    /** Фактическое состояние прицеливания, которое TACZ синхронизирует клиентам. */
    public static boolean isAiming(LivingEntity entity) {
        if (!isLoaded()) {
            return false;
        }
        try {
            return IGunOperator.fromLivingEntity(entity).getSynIsAiming();
        } catch (LinkageError absentMod) {
            return false;
        }
    }

    /** Идёт ли сейчас досылание/ручное взведение по состоянию TACZ. */
    public static boolean isBolting(LivingEntity entity) {
        if (!isLoaded()) {
            return false;
        }
        try {
            return IGunOperator.fromLivingEntity(entity).getSynIsBolting();
        } catch (LinkageError absentMod) {
            return false;
        }
    }

    /** Последний ответ TACZ: {@code null}, если выстрелов ещё не было. */
    public static ShootResult lastResult(LivingEntity shooter) {
        return LAST_RESULT.get(shooter);
    }

    /**
     * Снимок внутренних и синхронизированных состояний TACZ.
     * Вызывается диагностикой после отказа shoot(), не меняет состояние оружия.
     */
    public static String describeOperatorState(LivingEntity shooter) {
        if (!isLoaded()) {
            return "TACZ не загружен";
        }
        try {
            IGunOperator operator = IGunOperator.fromLivingEntity(shooter);
            ShooterDataHolder data = operator.getDataHolder();
            ItemStack currentGun = data.currentGunItem == null ? ItemStack.EMPTY : data.currentGunItem.get();
            String currentGunName = currentGun.isEmpty() ? "-" : currentGun.getItem().toString();
            ReloadState reload = operator.getSynReloadState();
            ItemStack hand = shooter.getMainHandItem();
            String handGunId = isGun(hand) ? String.valueOf(((IGun) hand.getItem()).getGunId(hand)) : "-";
            return "TACZ{"
                    + "shootCdSync=" + operator.getSynShootCoolDown()
                    + ",drawCd=" + operator.getSynDrawCoolDown()
                    + ",reload=" + (reload == null ? "null" : reload.getStateType())
                    + ",bolting=" + operator.getSynIsBolting()
                    + ",aim=" + operator.getSynIsAiming()
                    + ",aimProgress=" + operator.getSynAimingProgress()
                    + ",sprint=" + operator.getSynSprintTime()
                    + ",currentGun=" + currentGunName
                    + ",currentGunId=" + data.currentGunId
                    + ",handGunId=" + handGunId
                    + ",scriptFailed=" + data.gunScriptFailed
                    + ",baseTs=" + data.baseTimestamp
                    + ",shootTs=" + data.shootTimestamp
                    + ",lastShootTs=" + data.lastShootTimestamp
                    + ",reloadTs=" + data.reloadTimestamp
                    + ",drawTs=" + data.drawTimestamp
                    + "}";
        } catch (LinkageError absentMod) {
            return "TACZ state unavailable: " + absentMod.getClass().getSimpleName();
        }
    }

    /**
     * Идёт ли перезарядка по состоянию TACZ.
     *
     * <p>Ствол во время перезарядки уходит с плеча, поэтому прицел после неё
     * надо ставить заново, а не считать прежний.
     */
    public static boolean isReloading(LivingEntity entity) {
        if (!isLoaded()) {
            return false;
        }
        try {
            ReloadState state = IGunOperator.fromLivingEntity(entity).getSynReloadState();
            return state != null && state.getStateType().isReloading();
        } catch (LinkageError absentMod) {
            return false;
        }
    }

    /**
     * Нужно ли перезарядиться до занятия стойки прицеливания.
     *
     * <p>Патрон в патроннике учитывается отдельно: оружие с пустым магазином,
     * но заряженным патронником должно иметь возможность сделать последний выстрел.
     * Перезаряжаемся заранее только если в инвентаре есть совместимые патроны.
     */
    public static boolean needsReloadBeforeAiming(LivingEntity entity) {
        if (!isLoaded()) {
            return false;
        }
        ItemStack hand = entity.getMainHandItem();
        if (!isGun(hand)) {
            return false;
        }
        try {
            IGun gun = (IGun) hand.getItem();
            if (gun.getCurrentAmmoCount(hand) > 0 || gun.hasBulletInBarrel(hand)) {
                return false;
            }
            return hasCompatibleAmmoInInventory(entity, gun, hand);
        } catch (LinkageError absentMod) {
            return false;
        }
    }

    /**
     * Есть ли чем стрелять: патрон в патроннике, патроны в магазине или
     * совместимые патроны в инвентаре.
     *
     * <p>Без единого патрона стойка прицеливания бессмысленна: страж только
     * держит оружие у плеча и не может выстрелить. Без мода или без оружия
     * в руке проверка ничего не запрещает — там решение остаётся за прежней
     * логикой.
     */
    public static boolean hasAmmoToAim(LivingEntity entity) {
        if (!isLoaded()) {
            return true;
        }
        ItemStack hand = entity.getMainHandItem();
        if (!isGun(hand)) {
            return true;
        }
        try {
            IGun gun = (IGun) hand.getItem();
            if (gun.getCurrentAmmoCount(hand) > 0 || gun.hasBulletInBarrel(hand)) {
                return true;
            }
            return hasCompatibleAmmoInInventory(entity, gun, hand);
        } catch (LinkageError absentMod) {
            return true;
        }
    }

    private static boolean hasCompatibleAmmoInInventory(LivingEntity entity, IGun gun, ItemStack hand) {
        boolean[] compatibleAmmoFound = {false};
        entity.getCapability(ForgeCapabilities.ITEM_HANDLER, null).ifPresent(handler -> {
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                if (matches(gun, hand, handler.getStackInSlot(slot))) {
                    compatibleAmmoFound[0] = true;
                    break;
                }
            }
        });
        return compatibleAmmoFound[0];
    }

    /**
     * Гарантирует, что TACZ уже распознал оружие перед запросом перезарядки.
     * Первый вызов может только выполнить draw; в таком случае вернёт false,
     * чтобы вызывающая сторона повторила reload на следующем тике.
     */
    public static boolean prepareForReload(LivingEntity entity) {
        if (!isLoaded() || !isGun(entity.getMainHandItem())) {
            return false;
        }
        try {
            IGunOperator operator = IGunOperator.fromLivingEntity(entity);
            if (needsDraw(operator)) {
                operator.draw(entity::getMainHandItem);
                return false;
            }
            return true;
        } catch (LinkageError absentMod) {
            return false;
        }
    }

    /**
     * Что видит TACZ в руке и в инвентаре стрелка.
     *
     * <p>Нужен, потому что и мод, и {@link #fire} молчат в самом частом
     * тупике: магазин пуст, а перезарядка отклонена. Строка показывает
     * требуемый калибр, состояние магазина и каждый патрон в инвентаре с
     * вердиктом {@code IAmmo.isAmmoOfGun}.
     */
    public static String describe(LivingEntity shooter) {
        if (!isLoaded()) {
            return "TACZ не загружен";
        }
        ItemStack hand = shooter.getMainHandItem();
        if (!isGun(hand)) {
            return "в руке не ствол";
        }
        try {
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
        } catch (LinkageError absentMod) {
            return "TACZ не отвечает";
        }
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

    /** Тот же критерий, по которому TACZ решает, есть ли чем перезаряжать. */
    private static boolean matches(IGun gun, ItemStack hand, ItemStack stack) {
        if (stack.getItem() instanceof IAmmo ammo) {
            return ammo.isAmmoOfGun(hand, stack);
        }
        if (stack.getItem() instanceof IAmmoBox box) {
            return box.isAmmoBoxOfGun(hand, stack);
        }
        return false;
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
     * Знает ли TACZ, какое оружие в руке.
     *
     * <p>Это состояние заполняет только {@code draw()}. Пока оно пустое,
     * {@code shoot()} отвечает {@code UNKNOWN_FAIL}, не доходя до своего
     * тела, — то есть {@code NOT_DRAW} оттуда не приходит и сам себя такой
     * тупик не лечит.
     */
    private static boolean needsDraw(IGunOperator operator) {
        ShooterDataHolder data = operator.getDataHolder();
        return data.currentGunItem == null || data.currentGunId == null || data.gunScriptFailed;
    }

    /**
     * Готово ли оружие к стрельбе: мод уже знает, из чего стреляют.
     *
     * <p>{@code draw()} в TACZ снимает прицел, поэтому показывать оружие
     * нужно до подъёма, а не в момент первого выстрела.
     */
    public static boolean isDrawn(LivingEntity entity) {
        if (!isLoaded() || !isGun(entity.getMainHandItem())) {
            return true;
        }
        try {
            return !needsDraw(IGunOperator.fromLivingEntity(entity));
        } catch (LinkageError absentMod) {
            return true;
        }
    }

    /** Идёт ли сейчас показ оружия по состоянию TACZ. */
    public static boolean isDrawing(LivingEntity entity) {
        if (!isLoaded()) {
            return false;
        }
        try {
            return IGunOperator.fromLivingEntity(entity).getSynDrawCoolDown() > 0;
        } catch (LinkageError absentMod) {
            return false;
        }
    }

    /** Показывает оружие в руке без выстрела; повторные вызовы мод отсекает сам. */
    public static void prepareDraw(LivingEntity entity) {
        if (!isLoaded() || !isGun(entity.getMainHandItem())) {
            return;
        }
        try {
            IGunOperator operator = IGunOperator.fromLivingEntity(entity);
            if (needsDraw(operator)) {
                operator.draw(entity::getMainHandItem);
            }
        } catch (LinkageError absentMod) {
            // Без TACZ показывать нечего.
        }
    }

    /**
     * Стреляет из оружия в руке по направлению на цель.
     *
     * <p>Углы считаем сами: TACZ ждёт направление выстрела, а не «в цель».
     * Перед первым выстрелом просим мод показать оружие ({@code draw()}):
     * без этого он не знает, из чего стреляют.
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
            if (isGun(shooter.getMainHandItem()) && needsDraw(operator)) {
                operator.draw(shooter::getMainHandItem);
                return FireOutcome.WAIT;
            }
            ShootResult result = operator.shoot(() -> pitch, () -> yaw);
            LAST_RESULT.put(shooter, result);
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
