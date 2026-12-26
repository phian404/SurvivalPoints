package com.phian404.survivalpoints.client.render;

import com.phian404.survivalpoints.camp.emotion.NpcEmotion;

/** Не зависит от Minecraft: выбор кадров и плавность можно проверить обычным тестом. */
final class NpcEmotionAnimation {
    static final int FRAME_WIDTH = 32;
    static final int FRAME_HEIGHT = 16;
    static final int ATLAS_HEIGHT = 128;
    static final float MAX_DISTANCE = 14F;
    private static final float FADE_DISTANCE = 10F;

    static int frame(NpcEmotion emotion, float age) {
        return switch (emotion) {
            case BORED -> age >= 9F && age < 12F ? 1 : 0;
            case ANGRY -> age < 2F ? 2 : age < 6F ? 3 : 4;
            case ALERT -> 5;
            case RELOAD -> 6;
            case NONE -> -1;
        };
    }

    /** Быстрый подъём с едва заметным отскоком, без постоянного покачивания. */
    static float scale(float age) {
        float pop = clamp(age / 1.5F), settle = clamp((age - 1.5F) / 2F);
        float eased = 1F - (1F - pop) * (1F - pop);
        return 0.82F + 0.22F * eased - 0.04F * settle;
    }

    static float rise(float age) {
        return clamp(age / 2F) * 0.035F;
    }

    static float opacity(float age, int duration, double distanceSquared) {
        float fadeIn = clamp(age / 1.25F);
        float fadeOut = duration <= 0 ? 1F : clamp((duration - age) / 4F);
        float range = clamp((MAX_DISTANCE - (float) Math.sqrt(distanceSquared)) / (MAX_DISTANCE - FADE_DISTANCE));
        return fadeIn * fadeOut * range;
    }

    private static float clamp(float x) {
        return Math.max(0F, Math.min(1F, x));
    }

    private NpcEmotionAnimation() {}
}
