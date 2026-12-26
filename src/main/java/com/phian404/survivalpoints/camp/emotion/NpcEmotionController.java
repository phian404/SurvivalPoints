package com.phian404.survivalpoints.camp.emotion;

import java.util.function.IntSupplier;

/** Per-entity, server-side UI state; independent of AI and deliberately not saved. */
public final class NpcEmotionController {
    private static final int ALERT_COOLDOWN = NpcEmotion.ALERT.durationTicks() + 120;
    private static final int ANGER_COOLDOWN = 160;
    private static final int ANGER_AFTER_ALERT_WINDOW = 24;
    private static final int ALERT_PRIORITY_TICKS = 12;
    private static final int SAME_FARM_ACTION_COOLDOWN = 72;

    private final IntSupplier idleDelay;
    private NpcEmotion active = NpcEmotion.NONE;
    private long startTick;
    private int remaining;
    private int idleRemaining;
    private int alertCooldown;
    private int angerCooldown;
    private int pendingAnger;
    private boolean hadTarget;
    private NpcEmotion pendingFarmAction = NpcEmotion.NONE;
    private NpcEmotion lastFarmAction = NpcEmotion.NONE;
    private int farmActionCooldown;

    /** The idle delay is sampled only at the start of an idle period and after each boredom bubble. */
    public NpcEmotionController(IntSupplier idleDelay) {
        this.idleDelay = idleDelay;
    }

    /** Records work already done this tick; interrupted reactions are not replayed later. */
    public void recordFarmAction(NpcEmotion action) {
        if (action.isFarmAction()) pendingFarmAction = action;
    }

    /**
     * Advances by one tick and returns an atomic type/start tick pair for entity data sync.
     * ALERT interrupts everything; ANGRY can follow an alert if a hit actually occurred.
     * Reload is a live visual signal, never a command or a timer invented by this layer.
     */
    public int tick(long gameTime, boolean enabled, boolean idle, boolean hasTarget, boolean hurtByCreature,
                    boolean reloading) {
        if (alertCooldown > 0) alertCooldown--;
        if (angerCooldown > 0) angerCooldown--;
        if (pendingAnger > 0) pendingAnger--;
        if (remaining > 0) remaining--;
        if (farmActionCooldown > 0) farmActionCooldown--;
        NpcEmotion farmAction = pendingFarmAction;
        pendingFarmAction = NpcEmotion.NONE;

        if (!enabled) {
            idleRemaining = 0;
            pendingAnger = 0;
            hadTarget = false;
            show(NpcEmotion.NONE, gameTime);
            return active.pack(startTick);
        }
        boolean sawNewThreat = hasTarget && !hadTarget;
        hadTarget = hasTarget;

        if (hurtByCreature && angerCooldown == 0 && active != NpcEmotion.ANGRY) {
            pendingAnger = ANGER_AFTER_ALERT_WINDOW;
        }
        if (!idle || hasTarget || reloading || pendingAnger > 0
                || farmAction.isFarmAction() || active.isFarmAction()) {
            idleRemaining = 0;
        }

        if (sawNewThreat && alertCooldown == 0) {
            show(NpcEmotion.ALERT, gameTime);
            alertCooldown = ALERT_COOLDOWN;
        } else if (active == NpcEmotion.ALERT && remaining > 0
                && (pendingAnger == 0 || remaining > NpcEmotion.ALERT.durationTicks() - ALERT_PRIORITY_TICKS)) {
            // A hit can replace the alert after its initial beat; do not queue anger for six seconds.
        } else if (pendingAnger > 0) {
            show(NpcEmotion.ANGRY, gameTime);
            pendingAnger = 0;
            angerCooldown = ANGER_COOLDOWN;
        } else if (active == NpcEmotion.ANGRY && remaining > 0) {
            // A sustained lower-priority state will be shown after the reaction.
        } else if (reloading) {
            show(NpcEmotion.RELOAD, gameTime);
        } else if (!hasTarget && farmAction.isFarmAction()
                && (farmAction != lastFarmAction || farmActionCooldown == 0)) {
            show(farmAction, gameTime);
            lastFarmAction = farmAction;
            farmActionCooldown = SAME_FARM_ACTION_COOLDOWN;
        } else if (active.isFarmAction() && remaining > 0 && !hasTarget) {
            // A rapid series of same-kind plots neither refreshes nor extends the bubble.
        } else if (!idle || hasTarget) {
            show(NpcEmotion.NONE, gameTime);
        } else if (active != NpcEmotion.BORED || remaining == 0) {
            if (idleRemaining == 0) {
                idleRemaining = Math.max(1, idleDelay.getAsInt());
            }
            if (--idleRemaining == 0) {
                if (active == NpcEmotion.BORED) show(NpcEmotion.NONE, gameTime);
                show(NpcEmotion.BORED, gameTime);
            } else {
                show(NpcEmotion.NONE, gameTime);
            }
        }
        return active.pack(startTick);
    }

    private void show(NpcEmotion next, long gameTime) {
        if (active == next) return;
        active = next;
        remaining = next.durationTicks();
        if (next != NpcEmotion.NONE) startTick = gameTime;
    }
}
