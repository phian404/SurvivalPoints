package com.phian404.survivalpoints.camp.emotion;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static com.phian404.survivalpoints.camp.emotion.NpcEmotion.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class NpcEmotionControllerTest {
    private long now;

    @Test
    void boredomWaitsForConsecutiveIdleTicksAndRestartsAfterAnInterruption() {
        AtomicInteger samples = new AtomicInteger();
        var npc = new NpcEmotionController(() -> {
            samples.incrementAndGet();
            return 4;
        });
        for (int i = 0; i < 3; i++) assertEquals(NONE, tick(npc, true, false, false, false));
        assertEquals(NONE, tick(npc, false, false, false, false));
        for (int i = 0; i < 3; i++) assertEquals(NONE, tick(npc, true, false, false, false));
        int first = npc.tick(now++, true, true, false, false, false);
        assertEquals(BORED, fromPacked(first));
        assertEquals(2, samples.get());
        for (int i = 0; i < BORED.durationTicks() - 1; i++) {
            assertEquals(first, npc.tick(now++, true, true, false, false, false));
        }
        assertEquals(NONE, tick(npc, true, false, false, false));
        for (int i = 0; i < 2; i++) assertEquals(NONE, tick(npc, true, false, false, false));
        int second = npc.tick(now++, true, true, false, false, false);
        assertEquals(BORED, fromPacked(second));
        assertEquals(7, startTick(first));
        assertEquals(10 + BORED.durationTicks(), startTick(second));
    }

    @Test
    void alertPreemptsReloadAndHasNoRepeatedPopupForAContinuousTarget() {
        var npc = new NpcEmotionController(() -> 4);
        assertEquals(RELOAD, tick(npc, false, false, false, true));
        assertEquals(ALERT, tick(npc, false, true, false, true));
        for (int i = 0; i < ALERT.durationTicks() - 1; i++) {
            assertEquals(ALERT, tick(npc, false, true, false, true));
        }
        assertEquals(RELOAD, tick(npc, false, true, false, true));
        assertEquals(NONE, tick(npc, false, true, false, false));
        assertEquals(NONE, tick(npc, false, false, false, false));
        assertEquals(NONE, tick(npc, false, true, false, false));
        for (int i = 0; i < 140; i++) assertEquals(NONE, tick(npc, false, true, false, false));
        assertEquals(NONE, tick(npc, false, false, false, false));
        assertEquals(ALERT, tick(npc, false, true, false, false));
    }

    @Test
    void hitDuringAlertQueuesAngerOnceThenResumesActualReload() {
        var npc = new NpcEmotionController(() -> 4);
        assertEquals(ALERT, tick(npc, false, true, true, true));
        for (int i = 0; i < 11; i++) {
            assertEquals(ALERT, tick(npc, false, true, false, true));
        }
        assertEquals(ANGRY, tick(npc, false, true, false, true));
        for (int i = 0; i < ANGRY.durationTicks() - 1; i++) {
            assertEquals(ANGRY, tick(npc, false, true, true, true));
        }
        assertEquals(RELOAD, tick(npc, false, true, true, true));
        assertEquals(NONE, tick(npc, false, true, true, false));
    }

    @Test
    void sleepOrLeavingTheCampClearsStateAndPendingReactions() {
        var npc = new NpcEmotionController(() -> 4);
        assertEquals(ALERT, tick(npc, false, true, true, true));
        assertEquals(NONE, fromPacked(npc.tick(now++, false, false, true, true, true)));
        assertEquals(NONE, tick(npc, false, false, false, false));
    }

    @Test
    void ageUsesTheSharedClockForLateTrackersAndHandlesWrapAndClockSkew() {
        var npc = new NpcEmotionController(() -> 4);
        long wrap = 1L << 27;
        int packed = npc.tick(wrap - 2, true, false, true, false, false);
        assertEquals(ALERT, fromPacked(packed));
        assertEquals(wrap - 2, startTick(packed));
        assertEquals(12, ageTicks(wrap + 10, startTick(packed)));
        assertEquals(0, ageTicks(wrap - 4, startTick(packed)));
        int afterWrap = ALERT.pack(wrap + 4);
        assertEquals(4, startTick(afterWrap));
        assertEquals(0, ageTicks(wrap - 1, startTick(afterWrap)));
    }

    @Test
    void repeatedFarmingDoesNotResetTheClockButARealDifferentActionCanReplaceIt() {
        var npc = new NpcEmotionController(() -> 1);
        npc.recordFarmAction(PLANT);
        int planting = npc.tick(now++, true, false, false, false, false);
        assertEquals(PLANT, fromPacked(planting));
        for (int i = 0; i < PLANT.durationTicks() - 1; i++) {
            npc.recordFarmAction(PLANT);
            assertEquals(planting, npc.tick(now++, true, true, false, false, false));
        }
        npc.recordFarmAction(PLANT);
        assertEquals(NONE, tick(npc, false, false, false, false));
        npc.recordFarmAction(HARVEST);
        int harvesting = npc.tick(now++, true, false, false, false, false);
        assertEquals(HARVEST, fromPacked(harvesting));
        assertEquals(PLANT.durationTicks() + 1, startTick(harvesting));
        npc.recordFarmAction(PLANT);
        assertEquals(PLANT, tick(npc, false, false, false, false));
    }

    @Test
    void higherPriorityAndDisabledStatesConsumeFarmActionsWithoutReplay() {
        var npc = new NpcEmotionController(() -> 5);
        npc.recordFarmAction(HARVEST);
        assertEquals(ALERT, tick(npc, false, true, false, false));
        for (int i = 0; i < ALERT.durationTicks() - 1; i++) {
            npc.recordFarmAction(PLANT);
            assertEquals(ALERT, tick(npc, false, false, false, false));
        }
        assertEquals(NONE, tick(npc, false, false, false, false));
        npc.recordFarmAction(HARVEST);
        assertEquals(ANGRY, tick(npc, false, false, true, false));
        for (int i = 0; i < ANGRY.durationTicks() - 1; i++) {
            assertEquals(ANGRY, tick(npc, false, false, false, false));
        }
        assertEquals(NONE, tick(npc, false, false, false, false));
        npc.recordFarmAction(HARVEST);
        assertEquals(NONE, fromPacked(npc.tick(now++, false, false, false, false, false)));
        assertEquals(NONE, tick(npc, false, false, false, false));
    }

    private NpcEmotion tick(NpcEmotionController npc, boolean idle, boolean target, boolean hit, boolean reloading) {
        return fromPacked(npc.tick(now++, true, idle, target, hit, reloading));
    }
}
