package com.phian404.survivalpoints.client;

import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.resource.GunDisplayInstance;
import dev.kosmx.playerAnim.api.layered.AnimationStack;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer;
import dev.kosmx.playerAnim.api.layered.ModifierLayer;
import dev.kosmx.playerAnim.api.layered.modifier.AbstractFadeModifier;
import dev.kosmx.playerAnim.api.layered.modifier.SpeedModifier;
import dev.kosmx.playerAnim.core.data.KeyframeAnimation;
import dev.kosmx.playerAnim.core.util.Ease;
import dev.kosmx.playerAnim.impl.animation.AnimationApplier;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Plays TaCZ gun-pack PlayerAnimator clips on the SurvivalPoints humanoid model.
 *
 * <p>This is an optional visual adapter only. It does not own reload timing,
 * ammunition, or any other gameplay state; TaCZ events remain authoritative.
 */
public final class NpcReloadPlayerAnimator {
    private static final int ANIMATION_LAYER_PRIORITY = 95;
    private static final int FADE_IN_TICKS = 3;
    private static final int FADE_OUT_TICKS = 6;
    private static final Map<Integer, State> ACTIVE = new HashMap<>();

    private NpcReloadPlayerAnimator() {
    }

    public static boolean begin(BaseGuardianEntity entity, ItemStack gunStack) {
        if (!entity.level().isClientSide || !(gunStack.getItem() instanceof IGun gun)) {
            return false;
        }

        Optional<GunDisplayInstance> display = TimelessAPI.getGunDisplay(gunStack);
        if (display.isEmpty()) {
            return false;
        }

        ResourceLocation animationSet = display.get().getPlayerAnimator3rd();
        if (animationSet == null) {
            return false;
        }

        Optional<KeyframeAnimation> reloadAnimation =
                NpcReloadAnimationAssets.get().find(animationSet, "reload_upper");
        if (reloadAnimation.isEmpty() || reloadAnimation.get().getLength() <= 0) {
            return false;
        }

        float playbackSpeed = reloadPlaybackSpeed(gun, gunStack, reloadAnimation.get());
        State state = new State(entity, animationSet, reloadAnimation.get(), playbackSpeed);
        ACTIVE.put(entity.getId(), state);
        return true;
    }

    /**
     * Applies the current clip after HumanoidModel.setupAnim and TaCZ's pose mixins.
     * Returns true while this reload is owned by PlayerAnimator, including the
     * short interval after its clip ends but before TaCZ reports reload completion.
     */
    public static boolean apply(BaseGuardianEntity entity, HumanoidModel<?> model, float partialTick) {
        State state = ACTIVE.get(entity.getId());
        if (state == null || !state.uuid.equals(entity.getUUID()) || state.finishing) {
            return false;
        }

        if (state.player != null && state.player.isActive()) {
            state.applier.setTickDelta(Mth.clamp(partialTick, 0.0F, 1.0F));
            state.applier.updatePart("head", model.head);
            state.applier.updatePart("torso", model.body);
            state.applier.updatePart("rightArm", model.rightArm);
            state.applier.updatePart("leftArm", model.leftArm);
        }
        return true;
    }

    public static void finish(BaseGuardianEntity entity) {
        State state = ACTIVE.get(entity.getId());
        if (state == null || !state.uuid.equals(entity.getUUID()) || state.finishing) {
            return;
        }

        state.finishing = true;
        state.finishedAt = entity.level().getGameTime();
        state.once.replaceAnimationWithFade(
                AbstractFadeModifier.standardFadeIn(FADE_OUT_TICKS, Ease.INOUTSINE), null);
    }

    public static void tick(ClientLevel level) {
        Iterator<Map.Entry<Integer, State>> iterator = ACTIVE.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, State> entry = iterator.next();
            State state = entry.getValue();
            Entity tracked = level.getEntity(entry.getKey());

            if (!(tracked instanceof BaseGuardianEntity guardian)
                    || guardian.isRemoved()
                    || !guardian.getUUID().equals(state.uuid)) {
                iterator.remove();
                continue;
            }

            state.stack.tick();
            long now = level.getGameTime();
            if (state.finishing) {
                if (now - state.finishedAt >= FADE_OUT_TICKS) {
                    iterator.remove();
                }
            } else if (now - state.startedAt > state.expectedDurationTicks + 40L) {
                // Defensive cleanup if a finish event is lost during a dimension or level transition.
                iterator.remove();
            }
        }
    }

    public static void clear(BaseGuardianEntity entity) {
        State state = ACTIVE.get(entity.getId());
        if (state != null && state.uuid.equals(entity.getUUID())) {
            ACTIVE.remove(entity.getId());
        }
    }

    public static void clearAll() {
        ACTIVE.clear();
    }

    private static float reloadPlaybackSpeed(IGun gun, ItemStack stack, KeyframeAnimation animation) {
        try {
            return TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).map(index -> {
                var reload = index.getGunData().getReloadData();
                if (reload == null || reload.getCooldown() == null) {
                    return 1.0F;
                }

                boolean empty = gun.getCurrentAmmoCount(stack) <= 0;
                float seconds = empty
                        ? reload.getCooldown().getEmptyTime()
                        : reload.getCooldown().getTacticalTime();
                if (!(seconds > 0.0F)) {
                    return 1.0F;
                }

                return Mth.clamp(animation.getLength() / (seconds * 20.0F), 0.05F, 4.0F);
            }).orElse(1.0F);
        } catch (RuntimeException | LinkageError ignored) {
            return 1.0F;
        }
    }

    private static final class State {
        private final UUID uuid;
        private final long startedAt;
        private final long expectedDurationTicks;
        private final AnimationStack stack = new AnimationStack();
        private final SpeedModifier speed = new SpeedModifier(1.0F);
        private final ModifierLayer<IAnimation> once = new ModifierLayer<>(null, speed);
        private final AnimationApplier applier;
        private final KeyframeAnimationPlayer player;
        private final ResourceLocation animationSet;
        private boolean finishing;
        private long finishedAt = -1L;

        private State(BaseGuardianEntity entity, ResourceLocation animationSet,
                      KeyframeAnimation animation, float playbackSpeed) {
            this.uuid = entity.getUUID();
            this.startedAt = entity.level().getGameTime();
            this.animationSet = animationSet;
            this.speed.speed = playbackSpeed;
            this.player = new KeyframeAnimationPlayer(animation);
            this.expectedDurationTicks = (long) Math.ceil(animation.getLength() / playbackSpeed);
            this.stack.addAnimLayer(ANIMATION_LAYER_PRIORITY, once);
            this.once.replaceAnimationWithFade(
                    AbstractFadeModifier.standardFadeIn(FADE_IN_TICKS, Ease.INOUTSINE), player);
            this.applier = new AnimationApplier(stack);
        }
    }
}
