package com.phian404.survivalpoints.client;

import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.ai.NpcGuns;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.event.common.GunMeleeEvent;
import com.tacz.guns.api.event.common.GunShootEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.sound.GunSoundInstance;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.config.common.GunConfig;
import com.tacz.guns.init.ModSounds;
import com.tacz.guns.resource.pojo.data.gun.Bolt;
import com.tacz.guns.sound.SoundManager;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.ModList;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Client-side bridge for TaCZ Guardian reload, firing and melee presentation.
 *
 * <p>Reload presentation is driven by the synchronized TaCZ reload state rather
 * than GunReloadEvent: NPC reloads are initiated by server AI, while that event
 * is primarily emitted by TaCZ's client input path for players.
 */
public final class NpcReloadClientEvents {
    private static final AtomicBoolean REGISTERED = new AtomicBoolean();
    private static final Map<Integer, ReloadTrack> RELOAD_TRACKING = new HashMap<>();
    /** Досылание магазина из дефолтного пака TaCZ: {@code assets/tacz/tacz_sounds/ak47/ak47_reload_magin.ogg}. */
    private static final ResourceLocation PACK_RELOAD_MAG_IN =
            new ResourceLocation("tacz", "ak47/ak47_reload_magin");

    private NpcReloadClientEvents() {
    }

    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        MinecraftForge.EVENT_BUS.addListener(NpcReloadClientEvents::onGunShoot);
        MinecraftForge.EVENT_BUS.addListener(NpcReloadClientEvents::onGunMelee);
        MinecraftForge.EVENT_BUS.addListener(NpcReloadClientEvents::onClientTick);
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
            RELOAD_TRACKING.clear();
            NpcReloadAnimation.clear();
            if (ModList.get().isLoaded("playeranimator")) {
                NpcReloadPlayerAnimator.clearAll();
            }
            return;
        }

        tickReloadPresentation(minecraft);
        NpcReloadAnimation.tick(minecraft.level, guardian ->
                IGunOperator.fromLivingEntity(guardian)
                        .getSynReloadState().getStateType().isReloading());
        if (ModList.get().isLoaded("playeranimator")) {
            NpcReloadPlayerAnimator.tick(minecraft.level);
        }
    }

    /**
     * Detects the synchronized false -> true reload transition on the client.
     * This works for AI-controlled entities even when TaCZ does not post its
     * client-input GunReloadEvent for them.
     */
    private static void tickReloadPresentation(Minecraft minecraft) {
        for (Entity entity : minecraft.level.entitiesForRendering()) {
            if (!(entity instanceof BaseGuardianEntity guardian)) {
                continue;
            }

            int entityId = guardian.getId();
            UUID uuid = guardian.getUUID();
            ReloadTrack track = RELOAD_TRACKING.get(entityId);
            if (track == null || !track.uuid.equals(uuid)) {
                track = new ReloadTrack(uuid);
                RELOAD_TRACKING.put(entityId, track);
            }

            boolean hasGun = NpcGuns.isGun(guardian.getMainHandItem());
            boolean reloading = hasGun && IGunOperator.fromLivingEntity(guardian)
                    .getSynReloadState().getStateType().isReloading();

            if (reloading && !track.reloading) {
                track.reloading = true;
                NpcReloadAnimation.begin(guardian);
                ItemStack gunStack = guardian.getMainHandItem();
                if (ModList.get().isLoaded("playeranimator")) {
                    NpcReloadPlayerAnimator.begin(guardian, gunStack);
                }
                playGunpackReloadSound(guardian, gunStack);
                com.mojang.logging.LogUtils.getLogger().info(
                        "Detected TaCZ NPC reload start: entity={}, gun={}", uuid, gunStack.getItem());
            } else if (!reloading && track.reloading) {
                track.reloading = false;
                NpcReloadAnimation.finish(guardian);
                if (ModList.get().isLoaded("playeranimator")) {
                    NpcReloadPlayerAnimator.finish(guardian);
                }
            }
        }

        Iterator<Map.Entry<Integer, ReloadTrack>> iterator = RELOAD_TRACKING.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, ReloadTrack> entry = iterator.next();
            Entity tracked = minecraft.level.getEntity(entry.getKey());
            if (!(tracked instanceof BaseGuardianEntity guardian)
                    || !guardian.getUUID().equals(entry.getValue().uuid)
                    || guardian.isRemoved()) {
                iterator.remove();
            }
        }
    }

    private static void logMissingReloadSound(IGun gun, ItemStack gunStack) {
        com.mojang.logging.LogUtils.getLogger().warn(
                "No reload sound could be resolved from TaCZ gun pack: gun={}, item={}",
                gun.getGunId(gunStack), gunStack.getItem());
    }

    private static void playGunpackReloadSound(BaseGuardianEntity entity, ItemStack gunStack) {
        if (!(gunStack.getItem() instanceof IGun gun)) {
            com.mojang.logging.LogUtils.getLogger().warn(
                    "Cannot resolve TaCZ reload sound for non-TaCZ NPC weapon: {}", gunStack.getItem());
            return;
        }

        boolean noAmmo = TimelessAPI.getCommonGunIndex(gun.getGunId(gunStack))
                .map(index -> {
                    Bolt bolt = index.getGunData().getBolt();
                    // Match TaCZ's own empty/tactical reload classification.
                    return bolt == Bolt.OPEN_BOLT
                            ? gun.getCurrentAmmoCount(gunStack) <= 0
                            : !gun.hasBulletInBarrel(gunStack);
                })
                .orElse(false);

        TimelessAPI.getGunDisplay(gunStack).ifPresentOrElse(display -> {
            String selected = noAmmo ? SoundManager.RELOAD_EMPTY_SOUND : SoundManager.RELOAD_TACTICAL_SOUND;
            String alternative = noAmmo ? SoundManager.RELOAD_TACTICAL_SOUND : SoundManager.RELOAD_EMPTY_SOUND;
            int distance = GunConfig.DEFAULT_GUN_OTHER_SOUND_DISTANCE.get();

            com.tacz.guns.client.sound.GunSoundInstance played =
                    SoundPlayManager.playClientSound(entity, display.getSounds(selected), 1.0F, 1.0F, distance);
            if (played == null) {
                played = SoundPlayManager.playClientSound(
                        entity, display.getSounds(alternative), 1.0F, 1.0F, distance);
            }
            if (played == null) {
                playReloadFallback(entity, gun, gunStack);
            }
        }, () -> playReloadFallback(entity, gun, gunStack));
    }

    /**
     * Запасной звук, если в паке оружия нет {@code reload_empty}/{@code reload_tactical}.
     *
     * <p>TACZ проигрывает звук перезарядки только в клиентском пути локального
     * игрока, у NPC его нет ни у кого, поэтому без фолбэка перезарядка стража
     * проходит молча — а это выглядит поломкой. Магазин дефолтного пака TaCZ
     * лежит в jar мода, поэтому звучит одинаково у любого оружия.
     *
     * <p>{@link SoundPlayManager#playClientSound} в этом пути создаёт звук с
     * {@code relative = true}, то есть у ушей игрока, а не у стража. Поэтому
     * экземпляр собирается напрямую с {@code relative = false}: он позиционный
     * и затухает от расстояния до NPC.
     */
    private static void playReloadFallback(BaseGuardianEntity entity, IGun gun, ItemStack gunStack) {
        logMissingReloadSound(gun, gunStack);
        int distance = GunConfig.DEFAULT_GUN_OTHER_SOUND_DISTANCE.get();
        Minecraft minecraft = Minecraft.getInstance();
        if (hasPackReloadSound(minecraft)) {
            minecraft.getSoundManager().play(new GunSoundInstance(ModSounds.GUN.get(), SoundSource.PLAYERS,
                    1.0F, 1.0F, entity, distance, PACK_RELOAD_MAG_IN, false, false, true));
            return;
        }
        entity.level().playLocalSound(entity.getX(), entity.getY(), entity.getZ(),
                SoundEvents.LEVER_CLICK, SoundSource.PLAYERS, 0.8F, 0.9F, false);
    }

    private static boolean hasPackReloadSound(Minecraft minecraft) {
        ResourceLocation path = new FileToIdConverter("tacz_sounds", ".ogg").idToFile(PACK_RELOAD_MAG_IN);
        return minecraft.getResourceManager().getResource(path).isPresent();
    }

    private static final class ReloadTrack {
        private final UUID uuid;
        private boolean reloading;

        private ReloadTrack(UUID uuid) {
            this.uuid = uuid;
        }
    }
}
