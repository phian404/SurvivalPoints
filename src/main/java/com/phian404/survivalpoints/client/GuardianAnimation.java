package com.phian404.survivalpoints.client;

import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.ai.NpcGuns;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;

/**
 * Общий фасад анимаций стража. Единственное, что вызывает остальной код —
 * модель ({@code GuardianModel.setupAnim}) и клиентские события TaCZ.
 *
 * <p>Выбор backend'а выполняется один раз за сессию в {@link Holder}:
 * {@code ModList.isLoaded("playeranimator")} проверяется при первом обращении,
 * а не на каждый кадр, и результат сохраняется до конца работы клиента.
 * Если создание PlayerAnimator-backend'а падает с ожидаемой ошибкой загрузки
 * ({@link LinkageError}, включая {@code NoClassDefFoundError} и
 * {@code ExceptionInInitializerError}, либо {@link RuntimeException}),
 * фасад остаётся на {@link NativeGuardianBackend} и пишет одну запись в лог.
 * Прочие {@code Error} ({@code OutOfMemoryError}, {@code ThreadDeath} и т.п.)
 * намеренно не перехватываются.
 */
public final class GuardianAnimation {
    /**
     * TEMPORARY DIAGNOSTIC: force the native TaCZ pose for Guardian guns.
     * Set to false after the in-game comparison; do not ship as a permanent
     * backend policy without confirming the result.
     */
    private static final boolean FORCE_NATIVE_TACZ_GUN_POSE = true;

    private GuardianAnimation() {
    }

    /**
     * Накладывает анимацию на готовую позу модели. Возвращает true, когда
     * backend менял позу и модель должна обновить оверлей скина на голове.
     */
    public static boolean apply(BaseGuardianEntity entity, HumanoidModel<?> model, float partialTick) {
        if (usesNativeBackend(entity)) {
            // Clear any previous PlayerAnimator state before the native TaCZ
            // pose takes ownership of this Guardian.
            Holder.BACKEND.forget(entity);
            return false;
        }
        return Holder.BACKEND.apply(entity, model, partialTick, GuardianPoseInputs.of(entity, partialTick));
    }

    /**
     * Выбор конвейера делается для конкретного стража, а не глобально по наличию
     * PlayerAnimator. NPC без оружия TaCZ и с обычным оружием сохраняют native-позу.
     */
    public static boolean usesNativeBackend(BaseGuardianEntity entity) {
        return !NpcGuns.isGun(entity.getMainHandItem())
                || FORCE_NATIVE_TACZ_GUN_POSE
                || Holder.BACKEND instanceof NativeGuardianBackend;
    }

    /**
     * True, когда руки на перезарядке ведёт клип: процедурный оверлей должен
     * уступить, иначе он каждый кадр перезаписывает повороты рук.
     */
    public static boolean reloadClipOwnsArms(BaseGuardianEntity entity) {
        return !usesNativeBackend(entity) && Holder.BACKEND.reloadClipOwnsArms(entity);
    }

    public static void tick(ClientLevel level) {
        Holder.BACKEND.tick(level);
    }

    public static boolean beginReload(BaseGuardianEntity entity, ItemStack gunStack) {
        return !usesNativeBackend(entity) && Holder.BACKEND.beginReload(entity, gunStack);
    }

    public static void finishReload(BaseGuardianEntity entity) {
        if (!usesNativeBackend(entity)) {
            Holder.BACKEND.finishReload(entity);
        }
    }

    public static void shot(BaseGuardianEntity entity, ItemStack gunStack) {
        if (!usesNativeBackend(entity)) {
            Holder.BACKEND.shot(entity, gunStack);
        }
    }

    public static void melee(BaseGuardianEntity entity, ItemStack gunStack) {
        if (!usesNativeBackend(entity)) {
            Holder.BACKEND.melee(entity, gunStack);
        }
    }

    public static void forget(BaseGuardianEntity entity) {
        Holder.BACKEND.forget(entity);
    }

    public static void resetAll() {
        Holder.BACKEND.resetAll();
    }

    /**
     * Ленивый holder: инициализация — при первом обращении к анимациям, уже
     * после того как клиентские моды загружены. Единственная точка, где
     * упоминается {@link PlayerAnimatorBackend}.
     */
    private static final class Holder {
        private static final GuardianAnimationBackend BACKEND = createBackend();

        private static GuardianAnimationBackend createBackend() {
            // Временный debug-переключатель: dev-клиент может грузить
            // PlayerAnimator даже при compileOnly, поэтому поведение без него
            // проверяется файлом native-anim.debug в каталоге игры (run/) или
            // в корне проекта (рабочая папка launch-конфигурации VS Code).
            if (new java.io.File("native-anim.debug").exists()
                    || new java.io.File("run/native-anim.debug").exists()) {
                com.mojang.logging.LogUtils.getLogger().info(
                        "native-anim.debug found: PlayerAnimator backend is off for this session");
                return NativeGuardianBackend.INSTANCE;
            }
            if (!ModList.get().isLoaded("playeranimator")) {
                return NativeGuardianBackend.INSTANCE;
            }
            try {
                return new PlayerAnimatorBackend();
            } catch (LinkageError | RuntimeException failure) {
                com.mojang.logging.LogUtils.getLogger().error(
                        "PlayerAnimator backend is unavailable, using the native model pipeline",
                        failure);
                return NativeGuardianBackend.INSTANCE;
            }
        }
    }
}
