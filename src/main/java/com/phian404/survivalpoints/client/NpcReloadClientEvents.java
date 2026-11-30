package com.phian404.survivalpoints.client;

import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.ai.NpcGuns;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.event.common.GunFinishReloadEvent;
import com.tacz.guns.api.event.common.GunMeleeEvent;
import com.tacz.guns.api.event.common.GunShootEvent;
import com.tacz.guns.api.event.common.GunReloadEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.config.common.GunConfig;
import com.tacz.guns.resource.pojo.data.gun.Bolt;
import com.tacz.guns.sound.SoundManager;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.ModList;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Клиентский адаптер событий TACZ для перезарядки NPC.
 * Загружается и регистрируется только если TACZ присутствует.
 */
public final class NpcReloadClientEvents {
    private static final AtomicBoolean REGISTERED = new AtomicBoolean();

    private NpcReloadClientEvents() {
    }

    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        MinecraftForge.EVENT_BUS.addListener(NpcReloadClientEvents::onGunReload);
        MinecraftForge.EVENT_BUS.addListener(NpcReloadClientEvents::onGunFinishReload);
        MinecraftForge.EVENT_BUS.addListener(NpcReloadClientEvents::onGunShoot);
        MinecraftForge.EVENT_BUS.addListener(NpcReloadClientEvents::onGunMelee);
        MinecraftForge.EVENT_BUS.addListener(NpcReloadClientEvents::onClientTick);
    }

    private static void onGunReload(GunReloadEvent event) {
        if (event.getLogicalSide() != LogicalSide.CLIENT
                || !(event.getEntity() instanceof BaseGuardianEntity guardian)) {
            return;
        }

        ItemStack gunStack = event.getGunItemStack();
        if (!NpcGuns.isGun(gunStack)) {
            return;
        }

        NpcReloadAnimation.begin(guardian);
        // PlayerAnimator is optional and client-only. Keep the procedural fallback
        // available when it is absent or the active gun pack has no reload_upper clip.
        if (ModList.get().isLoaded("playeranimator")) {
            NpcReloadPlayerAnimator.begin(guardian, gunStack);
        }
        playGunpackReloadSound(guardian, gunStack);
    }

    private static void onGunFinishReload(GunFinishReloadEvent event) {
        if (event.getLogicalSide() == LogicalSide.CLIENT
                && event.getEntity() instanceof BaseGuardianEntity guardian) {
            NpcReloadAnimation.finish(guardian);
            if (ModList.get().isLoaded("playeranimator")) {
                NpcReloadPlayerAnimator.finish(guardian);
            }
        }
    }

    private static void onGunShoot(GunShootEvent event) {
        if (event.getLogicalSide() != LogicalSide.CLIENT
                || !(event.getShooter() instanceof BaseGuardianEntity guardian)
                || !ModList.get().isLoaded("playeranimator")) {
            return;
        }

        NpcReloadPlayerAnimator.shoot(guardian, event.getGunItemStack());
    }

    private static void onGunMelee(GunMeleeEvent event) {
        if (event.getLogicalSide() != LogicalSide.CLIENT
                || !(event.getShooter() instanceof BaseGuardianEntity guardian)
                || !ModList.get().isLoaded("playeranimator")) {
            return;
        }

        NpcReloadPlayerAnimator.melee(guardian, event.getGunItemStack());
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            NpcReloadAnimation.clear();
            if (ModList.get().isLoaded("playeranimator")) {
                NpcReloadPlayerAnimator.clearAll();
            }
            return;
        }

        NpcReloadAnimation.tick(minecraft.level, guardian ->
                IGunOperator.fromLivingEntity(guardian)
                        .getSynReloadState().getStateType().isReloading());
        if (ModList.get().isLoaded("playeranimator")) {
            NpcReloadPlayerAnimator.tick(minecraft.level);
        }
    }

    private static void playFallbackReloadSound(BaseGuardianEntity entity) {
        // TACZ gunpack может не предоставлять reload_empty/reload_tactical
        // либо клиентский ресурс конкретного звука может отсутствовать.
        SoundPlayManager.playClientSound(entity,
                new ResourceLocation("minecraft", "item.crossbow.loading_middle"),
                0.85F, 1.0F, GunConfig.DEFAULT_GUN_OTHER_SOUND_DISTANCE.get());
    }

    private static void playGunpackReloadSound(BaseGuardianEntity entity, ItemStack gunStack) {
        if (!(gunStack.getItem() instanceof IGun gun)) {
            return;
        }

        boolean noAmmo = TimelessAPI.getCommonGunIndex(gun.getGunId(gunStack))
                .map(index -> {
                    Bolt bolt = index.getGunData().getBolt();
                    // Повторяем классификацию TACZ: для open-bolt проверяется магазин,
                    // для остальных систем — наличие патрона в патроннике.
                    return bolt == Bolt.OPEN_BOLT
                            ? gun.getCurrentAmmoCount(gunStack) <= 0
                            : !gun.hasBulletInBarrel(gunStack);
                })
                .orElse(false);

        TimelessAPI.getGunDisplay(gunStack).ifPresentOrElse(display -> {
            String selected = noAmmo ? SoundManager.RELOAD_EMPTY_SOUND : SoundManager.RELOAD_TACTICAL_SOUND;
            String alternative = noAmmo ? SoundManager.RELOAD_TACTICAL_SOUND : SoundManager.RELOAD_EMPTY_SOUND;
            int distance = GunConfig.DEFAULT_GUN_OTHER_SOUND_DISTANCE.get();

            // Сначала пробуем подходящий звук оружия, затем второй вариант gunpack.
            com.tacz.guns.client.sound.GunSoundInstance played =
                    SoundPlayManager.playClientSound(entity, display.getSounds(selected), 1.0F, 1.0F, distance);
            if (played == null) {
                played = SoundPlayManager.playClientSound(
                        entity, display.getSounds(alternative), 1.0F, 1.0F, distance);
            }
            if (played == null) {
                playFallbackReloadSound(entity);
            }
        }, () -> playFallbackReloadSound(entity));
    }
}
