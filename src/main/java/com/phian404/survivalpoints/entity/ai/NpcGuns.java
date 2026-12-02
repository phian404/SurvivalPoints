package com.phian404.survivalpoints.entity.ai;

import com.phian404.survivalpoints.compat.tacz.GunInterop;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Оружие TaCZ на сервере: состояния и правила поведения NPC.
 *
 * <p>Прямых импортов {@code com.tacz.*} здесь больше нет — доступ к API
 * идёт через фасад {@link GunInterop}. Этот класс держит правила: когда
 * целиться, когда перезаряжаться, что значит ответ мода на выстрел.
 *
 * <p>TaCZ подключён только на компиляцию и не обязателен для сервера: в
 * GameTest и в сборке без мода его классов нет. Фасад каждый вызов
 * перехватывает {@link LinkageError}, поэтому без мода метод отвечает
 * нейтрально («не оружие», «не целится») вместо падения.
 */
public final class NpcGuns {

    /** Последний ответ TaCZ на попытку выстрела — только для трассировки. */
    private static final Map<LivingEntity, Object> LAST_RESULT = new WeakHashMap<>();

    private NpcGuns() {
    }

    public static boolean isLoaded() {
        return GunInterop.isLoaded();
    }

    /** Оружие TaCZ ли это: обвесы, патроны и прочее снаряжение дают false. */
    public static boolean isGun(ItemStack stack) {
        return GunInterop.isGun(stack);
    }

    /** Патроны TaCZ (в том числе креативная коробка) ли это. */
    public static boolean isAmmo(ItemStack stack) {
        return GunInterop.isAmmo(stack);
    }

    /**
     * Сообщает TaCZ, что сущность прицелилась или опустила оружие.
     *
     * <p>Состояние серверное, клиентам его синхронизирует сам мод.
     */
    public static void setAiming(LivingEntity entity, boolean aiming) {
        GunInterop.setAiming(entity, aiming);
    }

    /** Фактическое состояние прицеливания, которое TaCZ синхронизирует клиентам. */
    public static boolean isAiming(LivingEntity entity) {
        return GunInterop.isAiming(entity);
    }

    /** Идёт ли сейчас досылание/ручное взведение по состоянию TaCZ. */
    public static boolean isBolting(LivingEntity entity) {
        return GunInterop.isBolting(entity);
    }

    /** Последний ответ TaCZ: {@code null}, если выстрелов ещё не было. */
    public static Object lastResult(LivingEntity shooter) {
        return LAST_RESULT.get(shooter);
    }

    /**
     * Снимок внутренних и синхронизированных состояний TaCZ.
     * Вызывается диагностикой после отказа shoot(), не меняет состояние оружия.
     */
    public static String describeOperatorState(LivingEntity shooter) {
        if (!isLoaded()) {
            return "TACZ не загружен";
        }
        Object snapshot = GunInterop.snapshot(shooter);
        if (!(snapshot instanceof GunInterop.OperatorSnapshot s)) {
            return "TACZ state unavailable";
        }
        String currentGunName = s.currentGun().isEmpty() ? "-" : s.currentGun().getItem().toString();
        ItemStack hand = shooter.getMainHandItem();
        String handGunId = isGun(hand) ? String.valueOf(GunInterop.gunId(hand)) : "-";
        return "TACZ{"
                + "shootCdSync=" + s.shootCoolDown()
                + ",drawCd=" + s.drawCoolDown()
                + ",reload=" + (s.reload() == null ? "null" : s.reload().toString())
                + ",bolting=" + s.bolting()
                + ",aim=" + s.aiming()
                + ",aimProgress=" + s.aimProgress()
                + ",sprint=" + s.sprintTime()
                + ",currentGun=" + currentGunName
                + ",currentGunId=" + s.currentGunId()
                + ",handGunId=" + handGunId
                + ",scriptFailed=" + s.scriptFailed()
                + ",baseTs=" + s.baseTs()
                + ",shootTs=" + s.shootTs()
                + ",lastShootTs=" + s.lastShootTs()
                + ",reloadTs=" + s.reloadTs()
                + ",drawTs=" + s.drawTs()
                + "}";
    }

    /**
     * Идёт ли перезарядка по состоянию TaCZ.
     *
     * <p>Ствол во время перезарядки уходит с плеча, поэтому прицел после неё
     * надо ставить заново, а не считать прежний.
     */
    public static boolean isReloading(LivingEntity entity) {
        return GunInterop.isReloading(entity);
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
            if (GunInterop.hasChamberedOrLoaded(hand)) {
                return false;
            }
            return GunInterop.inventoryHasCompatibleAmmo(entity, hand);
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
            if (GunInterop.hasChamberedOrLoaded(hand)) {
                return true;
            }
            return GunInterop.inventoryHasCompatibleAmmo(entity, hand);
        } catch (LinkageError absentMod) {
            return true;
        }
    }

    /**
     * Гарантирует, что TaCZ уже распознал оружие перед запросом перезарядки.
     * Первый вызов может только выполнить draw; в таком случае вернёт false,
     * чтобы вызывающая сторона повторила reload на следующем тике.
     */
    public static boolean prepareForReload(LivingEntity entity) {
        if (!isLoaded() || !isGun(entity.getMainHandItem())) {
            return false;
        }
        return GunInterop.prepareForReload(entity);
    }

    /**
     * Что видит TaCZ в руке и в инвентаре стрелка.
     *
     * <p>Нужен, потому что и мод, и {@link #fire} молчат в самом частом
     * тупике: магазин пуст, а перезарядка отклонена. Строка показывает
     * требуемый калибр, состояние магазина и каждый патрон в инвентаре с
     * вердиктом по калибру.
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
            ResourceLocation gunId = GunInterop.gunId(hand);
            ResourceLocation wanted = GunInterop.wantedAmmoId(gunId);
            StringBuilder line = new StringBuilder();
            line.append("ствол=").append(gunId)
                    .append(" нужен=").append(wanted);
            line.append(GunInterop.describeAmmoState(hand));
            GunInterop.appendAmmoSlots(line, hand, shooter);
            return line.toString();
        } catch (LinkageError absentMod) {
            return "TACZ не отвечает";
        }
    }

    /** Оружие готово к стрельбе: мод уже знает, из чего стреляют. */
    public static boolean isDrawn(LivingEntity entity) {
        if (!isLoaded() || !isGun(entity.getMainHandItem())) {
            return true;
        }
        return GunInterop.isDrawn(entity);
    }

    /** Идёт ли сейчас показ оружия по состоянию TaCZ. */
    public static boolean isDrawing(LivingEntity entity) {
        return GunInterop.isDrawing(entity);
    }

    /** Показывает оружие в руке без выстрела; повторные вызовы мод отсекает сам. */
    public static void prepareDraw(LivingEntity entity) {
        if (!isLoaded() || !isGun(entity.getMainHandItem())) {
            return;
        }
        GunInterop.prepareDraw(entity);
    }

    /**
     * Стреляет из оружия в руке по направлению на цель.
     *
     * <p>Углы считаем сами: TaCZ ждёт направление выстрела, а не «в цель».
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
            if (isGun(shooter.getMainHandItem()) && !GunInterop.isDrawn(shooter)) {
                GunInterop.draw(shooter);
                return FireOutcome.WAIT;
            }
            Object rawResult = GunInterop.fireOnce(shooter, pitch, yaw);
            if (rawResult == null) {
                return FireOutcome.FAILED;
            }
            String kind = rawResult.toString();
            LAST_RESULT.put(shooter, rawResult);
            // Ответ TaCZ разбираем по имени варианта: SUCCESS — выстрел,
            // NO_AMMO — пусто, NOT_DRAW/NEED_BOLT — мод ждёт действия стрелка,
            // остальное — временное состояние, просто подождать.
            return switch (kind) {
                case "SUCCESS" -> FireOutcome.FIRED;
                case "NO_AMMO" -> FireOutcome.NEEDS_RELOAD;
                case "NOT_DRAW" -> {
                    GunInterop.draw(shooter);
                    yield FireOutcome.WAIT;
                }
                case "NEED_BOLT" -> {
                    // Ручной затвор: мод ждёт от стрелка досылания патрона.
                    // Без bolt() такая винтовка не выстрелит никогда.
                    GunInterop.bolt(shooter);
                    yield FireOutcome.WAIT;
                }
                default -> FireOutcome.WAIT;
            };
        } catch (LinkageError absentMod) {
            return FireOutcome.FAILED;
        }
    }

    /** Начинает перезарядку; повторные вызовы мод отсекает сам. */
    public static void reload(LivingEntity entity) {
        GunInterop.reload(entity);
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
}
