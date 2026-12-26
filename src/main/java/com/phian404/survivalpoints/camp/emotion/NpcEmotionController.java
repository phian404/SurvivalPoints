package com.phian404.survivalpoints.camp.emotion;

import java.util.function.IntSupplier;

/** Per-entity, server-side UI state; independent of AI and deliberately not saved. */
public final class NpcEmotionController {
    private static final int ALERT_COOLDOWN = 120;
    private static final int ANGER_COOLDOWN = 160;
    private static final int ANGER_AFTER_ALERT_WINDOW = 24;

    private final IntSupplier idleDelay;
    private NpcEmotion active = NpcEmotion.NONE;
    private long startTick;
    private int remaining;
    private int idleRemaining;
    private int alertCooldown;
    private int angerCooldown;
    private int pendingAnger;
    private boolean hadTarget;

    /** The idle delay is sampled only at the start of an idle period and after each boredom bubble. */
    public NpcEmotionController(IntSupplier idleDelay) {
        this.idleDelay = idleDelay;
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
        if (!idle || hasTarget || reloading || pendingAnger > 0) {
            idleRemaining = 0;
        }

        if (sawNewThreat && alertCooldown == 0) {
            show(NpcEmotion.ALERT, gameTime);
            alertCooldown = ALERT_COOLDOWN;
        } else if (active == NpcEmotion.ALERT && remaining > 0) {
            // Let the alert finish if a new event did not replace it.
        } else if (pendingAnger > 0) {
            show(NpcEmotion.ANGRY, gameTime);
            pendingAnger = 0;
            angerCooldown = ANGER_COOLDOWN;
        } else if (active == NpcEmotion.ANGRY && remaining > 0) {
            // A sustained lower-priority state will be shown after the reaction.
        } else if (reloading) {
            show(NpcEmotion.RELOAD, gameTime);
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
