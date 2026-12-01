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

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Client-side bridge for TaCZ Guardian reload, firing and melee presentation.
 * <p>
 * Звук перезарядки идёт по маркерам {@code sound_effects} клипа анимации
 * конкретного ствола (их читает {@link #reloadMarkers} из файла пакета), как у
 * игрока: у паков нет «длинного» звука перезарядки — есть короткие
 * magout/magin/end, привязанные ко времени клипа.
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
                || !(event.getShooter() instanceof BaseGuardianEntity guardian)) {
            return;
        }

        NpcReloadAnimation.interruptByShot(guardian);
        GuardianAnimation.shot(guardian, event.getGunItemStack());
    }

    private static void onGunMelee(GunMeleeEvent event) {
        if (event.getLogicalSide() != LogicalSide.CLIENT
                || !(event.getShooter() instanceof BaseGuardianEntity guardian)) {
            return;
        }

        GuardianAnimation.melee(guardian, event.getGunItemStack());
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            RELOAD_TRACKING.clear();
            RELOAD_MARKERS.clear();
            TaCZAimInterpolation.clear();
            NpcReloadAnimation.clear();
            GuardianAnimation.resetAll();
            return;
        }

        tickReloadPresentation(minecraft);
        tickReloadMarkers(minecraft);
        NpcReloadAnimation.tick(minecraft.level, guardian ->
                IGunOperator.fromLivingEntity(guardian)
                        .getSynReloadState().getStateType().isReloading());
        GuardianAnimation.tick(minecraft.level);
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

            TaCZAimInterpolation.sample(guardian);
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
                GuardianAnimation.beginReload(guardian, gunStack);
                playGunpackReloadSound(guardian, gunStack);
                com.mojang.logging.LogUtils.getLogger().info(
                        "Detected TaCZ NPC reload start: entity={}, gun={}", uuid, gunStack.getItem());
            } else if (!reloading && track.reloading) {
                track.reloading = false;
                NpcReloadAnimation.finish(guardian);
                GuardianAnimation.finishReload(guardian);
            }
        }

        Iterator<Map.Entry<Integer, ReloadTrack>> iterator = RELOAD_TRACKING.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, ReloadTrack> entry = iterator.next();
            Entity tracked = minecraft.level.getEntity(entry.getKey());
            if (!(tracked instanceof BaseGuardianEntity guardian)
                    || !guardian.getUUID().equals(entry.getValue().uuid)
                    || guardian.isRemoved()) {
                TaCZAimInterpolation.forget(entry.getKey());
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

        // Основной путь: маркеры sound_effects из клипа анимации этого ствола —
        // те же magout/magin/end в те же моменты, что слышит игрок.
        Map<Float, ResourceLocation> markers = reloadMarkers(gunStack, noAmmo);
        if (!markers.isEmpty()) {
            RELOAD_MARKERS.put(entity.getId(), new ReloadMarkers(entity.getUUID(), markers));
            return;
        }
        markerLog("маркеров нет — играю общий звук пака, gun={}", gunStack.getItem());

        // Фолбэк: «длинный» звук из display, у большинства паков его нет.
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

    /** Маркеры одного стража: время клипа → звук из пака этого ствола. */
    private static final class ReloadMarkers {
        private final UUID uuid;
        private final TreeMap<Float, ResourceLocation> markers;
        private final Set<Float> played = new HashSet<>();

        private ReloadMarkers(UUID uuid, Map<Float, ResourceLocation> markers) {
            this.uuid = uuid;
            this.markers = new TreeMap<>(markers);
        }
    }

    private static final Map<Integer, ReloadMarkers> RELOAD_MARKERS = new HashMap<>();

    /** Звуковые события клипа reload: время (с) → звук из пака этого ствола. */
    private static Map<Float, ResourceLocation> reloadMarkers(ItemStack gunStack, boolean noAmmo) {
        return TimelessAPI.getGunDisplay(gunStack).flatMap(instance -> {
            // Клип берём у самого дисплея: gun-pack ассеты лежат внутри папки
            // пака (assets/tacz/custom/<pack>/assets/<ns>/...), по плоскому пути
            // ресурсов их нет, поэтому разбор display-JSON через ResourceManager
            // всегда возвращал пустоту и звук уходил в общий фолбэк.
            var assets = com.tacz.guns.client.resource.ClientAssetsManager.INSTANCE;
            var display = assets.getGunDisplay(instance.getDisplayId());
            ResourceLocation animation = display == null ? null : display.getAnimationLocation();
            if (animation == null) {
                markerLog("клип не задан, gun={}", gunStack.getItem());
                return Optional.empty();
            }
            var file = assets.getBedrockAnimations(animation);
            if (file == null) {
                markerLog("клип {} не загружен, gun={}", animation, gunStack.getItem());
                return Optional.empty();
            }
            String clipName = noAmmo ? "reload_empty" : "reload_tactical";
            var clip = file.getAnimations().get(clipName);
            if (clip == null) {
                clip = file.getAnimations().get("reload_tactical");
                clipName = "reload_tactical";
            }
            if (clip == null || clip.getSoundEffects() == null) {
                markerLog("в клипе {} нет sound_effects, gun={}", animation, gunStack.getItem());
                return Optional.empty();
            }
            Map<Float, ResourceLocation> markers = new TreeMap<>();
            clip.getSoundEffects().getKeyframes().forEach((time, sound) ->
                    markers.put(time.floatValue(), sound));
            if (markers.isEmpty()) {
                markerLog("клип {}:{} без маркеров, gun={}", animation, clipName, gunStack.getItem());
                return Optional.empty();
            }
            markerLog("клип {}:{} — маркеров {}, gun={}", animation, clipName, markers.size(), gunStack.getItem());
            return Optional.of(markers);
        }).orElse(Map.of());
    }

    private static void markerLog(String message, Object... arguments) {
        com.mojang.logging.LogUtils.getLogger().info("TaCZ NPC reload markers: " + message, arguments);
    }

    /** Тикающий playback маркеров: играет каждый маркер один раз по времени клипа. */
    private static void tickReloadMarkers(Minecraft minecraft) {
        if (RELOAD_MARKERS.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<Integer, ReloadMarkers>> iterator = RELOAD_MARKERS.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, ReloadMarkers> entry = iterator.next();
            Entity tracked = minecraft.level.getEntity(entry.getKey());
            if (!(tracked instanceof BaseGuardianEntity guardian)
                    || !guardian.getUUID().equals(entry.getValue().uuid)
                    || guardian.isRemoved()) {
                iterator.remove();
                continue;
            }
            float elapsed = NpcReloadAnimation.getPose(guardian, 0.0F).elapsedTicks() / 20.0F;
            ReloadMarkers trackedMarkers = entry.getValue();
            for (Map.Entry<Float, ResourceLocation> marker : trackedMarkers.markers.entrySet()) {
                // Пропущенный маркер (фриз, лаг) не догоняет: играем только те,
                // чьё время уже наступило и ещё не сыграно.
                if (!trackedMarkers.played.add(marker.getKey()) || elapsed < marker.getKey()) {
                    continue;
                }
                playMarkerSound(guardian, marker.getValue(), marker.getKey(), elapsed);
            }
            boolean finished = elapsed >= trackedMarkers.markers.lastKey() + 0.5F;
            boolean reloading = IGunOperator.fromLivingEntity(guardian)
                    .getSynReloadState().getStateType().isReloading();
            if (finished && !reloading) {
                iterator.remove();
            }
        }
    }

    private static void playMarkerSound(BaseGuardianEntity entity, ResourceLocation sound,
                                        float markerTime, float elapsed) {
        int distance = GunConfig.DEFAULT_GUN_OTHER_SOUND_DISTANCE.get();
        markerLog("играю {} на {}с (клип {}с), entity={}", sound, markerTime, elapsed, entity.getId());
        SoundPlayManager.playClientSound(entity, sound, 1.0F, 1.0F, distance, false);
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
