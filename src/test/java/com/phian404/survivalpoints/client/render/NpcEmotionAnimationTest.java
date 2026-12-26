package com.phian404.survivalpoints.client.render;

import com.phian404.survivalpoints.camp.emotion.NpcEmotion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NpcEmotionAnimationTest {
    @Test
    void lateObserverUsesTheCurrentFrameWithoutReplayingThePop() {
        int age = NpcEmotion.ageTicks(107L, 100);
        assertEquals(4, NpcEmotionAnimation.frame(NpcEmotion.ANGRY, age));
        assertEquals(1F, NpcEmotionAnimation.scale(age), 0.0001F);
        assertEquals(0F, NpcEmotionAnimation.opacity(28F, NpcEmotion.ANGRY.durationTicks(), 0));
    }

    @Test
    void angerBuildsAndRestingFaceBlinksOnce() {
        assertEquals(2, NpcEmotionAnimation.frame(NpcEmotion.ANGRY, 0F));
        assertEquals(3, NpcEmotionAnimation.frame(NpcEmotion.ANGRY, 3F));
        assertEquals(4, NpcEmotionAnimation.frame(NpcEmotion.ANGRY, 6F));
        assertEquals(0, NpcEmotionAnimation.frame(NpcEmotion.BORED, 8F));
        assertEquals(1, NpcEmotionAnimation.frame(NpcEmotion.BORED, 9F));
        assertEquals(0, NpcEmotionAnimation.frame(NpcEmotion.BORED, 12F));
        assertEquals(5, NpcEmotionAnimation.frame(NpcEmotion.ALERT, 4F));
        assertEquals(6, NpcEmotionAnimation.frame(NpcEmotion.RELOAD, 4F));
        assertEquals(-1, NpcEmotionAnimation.frame(NpcEmotion.NONE, 4F));
    }

    @Test
    void showsOnlyBrieflyAndFadesBeforeDistantCutoff() {
        assertEquals(0F, NpcEmotionAnimation.opacity(0F, 24, 0));
        assertEquals(1F, NpcEmotionAnimation.opacity(4F, 24, 100));
        assertEquals(0.5F, NpcEmotionAnimation.opacity(4F, 24, 144));
        assertEquals(0.5F, NpcEmotionAnimation.opacity(22F, 24, 0));
        assertEquals(0F, NpcEmotionAnimation.opacity(24F, 24, 0));
        assertEquals(0F, NpcEmotionAnimation.opacity(4F, 24, 196));
        assertEquals(1F, NpcEmotionAnimation.opacity(100F, 0, 0));
    }

    @Test
    void popsAndSettlesWithoutBobbing() {
        assertTrue(NpcEmotionAnimation.scale(0F) < 1F);
        assertTrue(NpcEmotionAnimation.scale(1.5F) > 1F);
        assertEquals(1F, NpcEmotionAnimation.scale(4F), 0.0001F);
        assertEquals(NpcEmotionAnimation.rise(3F), NpcEmotionAnimation.rise(16F));
    }
}
