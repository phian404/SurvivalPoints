package com.phian404.survivalpoints.client.render;

import com.phian404.survivalpoints.camp.emotion.NpcEmotion;
import org.junit.jupiter.api.Test;

import static com.phian404.survivalpoints.camp.emotion.NpcEmotion.*;
import static org.junit.jupiter.api.Assertions.*;

class NpcEmotionAnimationTest {
    @Test
    void lateObserverUsesTheCurrentFrameWithoutReplayingThePop() {
        int age = NpcEmotion.ageTicks(107L, 100);
        assertEquals(4, NpcEmotionAnimation.frame(ANGRY, age));
        assertEquals(1F, NpcEmotionAnimation.scale(ANGRY, age), 0.0001F);
        assertEquals(0F, NpcEmotionAnimation.opacity(ANGRY.durationTicks(), ANGRY.durationTicks(), 0));
    }

    @Test
    void everyReactionUsesAnActualFrameSequence() {
        assertFrames(BORED, new float[]{0,8,11,22,25}, 0,1,0,1,0);
        assertFrames(ANGRY, new float[]{0,2,6,10,14,20,23}, 2,3,4,7,4,7,4);
        assertFrames(ALERT, new float[]{0,3,4}, 8,8,5);
        assertFrames(RELOAD, new float[]{0,4,8,12,16}, 6,9,10,6,9);
        assertFrames(PLANT, new float[]{0,4,8,29}, 11,12,13,13);
        assertFrames(HARVEST, new float[]{0,4,9,10,29}, 14,15,15,14,14);
        assertEquals(-1, NpcEmotionAnimation.frame(NONE, 4F));
    }

    private static void assertFrames(NpcEmotion emotion, float[] ages, int... frames) {
        for (int i = 0; i < ages.length; i++) {
            assertEquals(frames[i], NpcEmotionAnimation.frame(emotion, ages[i]), emotion + " at " + ages[i]);
            assertTrue((frames[i] + 1) * NpcEmotionAnimation.FRAME_HEIGHT <= NpcEmotionAnimation.ATLAS_HEIGHT);
        }
    }

    @Test
    void dropsOpacityInShortStepsAndRetainsRangeCutoff() {
        int duration = BORED.durationTicks(), step = NpcEmotion.OPACITY_STEP_TICKS;
        assertEquals(36, duration);
        assertEquals(0F, NpcEmotionAnimation.opacity(0F, duration, 0));
        assertEquals(1F, NpcEmotionAnimation.opacity(step - 0.01F, duration, 100));
        assertEquals(0.75F, NpcEmotionAnimation.opacity(step, duration, 0));
        assertEquals(0.75F, NpcEmotionAnimation.opacity(2 * step - 0.01F, duration, 0));
        assertEquals(0.5F, NpcEmotionAnimation.opacity(2 * step, duration, 0));
        assertEquals(0.5F, NpcEmotionAnimation.opacity(duration - 0.01F, duration, 0));
        assertEquals(0F, NpcEmotionAnimation.opacity(duration, duration, 0));
        assertEquals(0F, NpcEmotionAnimation.opacity(PLANT.durationTicks(), PLANT.durationTicks(), 0));
        assertEquals(0.5F, NpcEmotionAnimation.opacity(4F, duration, 144));
        assertEquals(0F, NpcEmotionAnimation.opacity(4F, duration, 196));
        assertEquals(1F, NpcEmotionAnimation.opacity(100F, 0, 0));
    }

    @Test
    void alertPopsHarderOnceAndThenSettles() {
        assertTrue(NpcEmotionAnimation.scale(ALERT, 2F) > NpcEmotionAnimation.scale(BORED, 2F));
        assertTrue(NpcEmotionAnimation.scale(BORED, 0F) < 1F);
        assertEquals(1F, NpcEmotionAnimation.scale(ALERT, 4F), 0.0001F);
        assertEquals(NpcEmotionAnimation.rise(3F), NpcEmotionAnimation.rise(16F));
    }
}
