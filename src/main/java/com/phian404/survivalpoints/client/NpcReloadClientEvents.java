package com.phian404.survivalpoints.client;

import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.ai.NpcGuns;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.event.common.GunFinishReloadEvent;
import com.tacz.guns.api.event.common.GunReloadEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.config.common.GunConfig;
import com.tacz.guns.resource.pojo.data.gun.Bolt;
import com.tacz.guns.sound.SoundManager;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod;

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
        playGunpackReloadSound(guardian, gunStack);
    }

    private static void onGunFinishReload(GunFinishReloadEvent event) {
        if (event.getLogicalSide() == LogicalSide.CLIENT
                && event.getEntity() instanceof BaseGuardianEntity guardian) {
            NpcReloadAnimation.finish(guardian);
        }
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            NpcReloadAnimation.clear();
            return;
        }

        NpcReloadAnimation.tick(minecraft.level, guardian ->
                com.tacz.guns.api.entity.IGunOperator.fromLivingEntity(guardian)
                        .getSynReloadState().getStateType().isReloading());
    }

    private static void playGunpackReloadSound(BaseGuardianEntity entity, ItemStack gunStack) {
        if (!(gunStack.getItem() instanceof IGun gun)) {
            return;
        }

        boolean emptyReload = TimelessAPI.getCommonGunIndex(gun.getGunId(gunStack))
                .map(index -> {
                    Bolt bolt = index.getGunData().getBolt();
                    int ammoCount = gun.getCurrentAmmoCount(gunStack)
                            + (gun.hasBulletInBarrel(gunStack) && bolt != Bolt.OPEN_BOLT ? 1 : 0);
                    return ammoCount <= 0;
                })
                .orElse(false);

        TimelessAPI.getGunDisplay(gunStack).ifPresent(display -> {
            String soundName = emptyReload
                    ? SoundManager.RELOAD_EMPTY_SOUND
                    : SoundManager.RELOAD_TACTICAL_SOUND;
            SoundPlayManager.playClientSound(
                    entity,
                    display.getSounds(soundName),
                    1.0F,
                    1.0F,
                    GunConfig.DEFAULT_GUN_OTHER_SOUND_DISTANCE.get());
        });
    }
}
