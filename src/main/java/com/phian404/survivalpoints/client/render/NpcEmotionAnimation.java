package com.phian404.survivalpoints.client.render;

import com.phian404.survivalpoints.camp.emotion.NpcEmotion;

/** Не зависит от Minecraft: выбор кадров и плавность можно проверить обычным тестом. */
final class NpcEmotionAnimation {
    static final int FRAME_WIDTH = 32;
    static final int FRAME_HEIGHT = 16;
    static final int ATLAS_HEIGHT = 256;
    static final float MAX_DISTANCE = 14F;
    private static final float FADE_DISTANCE = 10F;

    static int frame(NpcEmotion emotion, float age) {
        return switch (emotion) {
            case BORED -> age >= 8F && age < 11F || age >= 22F && age < 25F ? 1 : 0;
            case ANGRY -> age < 2F ? 2 : age < 6F ? 3
                    : age >= 10F && age < 14F || age >= 20F && age < 23F ? 7 : 4;
            case ALERT -> age < 4F ? 8 : 5;
            case RELOAD -> switch ((int) (age / 4F) % 3) {
                case 1 -> 9;
                case 2 -> 10;
                default -> 6;
            };
            case PLANT -> age < 4F ? 11 : age < 8F ? 12 : 13;
            case HARVEST -> age < 4F || age >= 10F ? 14 : 15;
            case NONE -> -1;
        };
    }

    /** Быстрый подъём с едва заметным отскоком, без постоянного покачивания. */
    static float scale(NpcEmotion emotion, float age) {
        float pop = clamp(age / 1.5F), settle = clamp((age - 1.5F) / 2F);
        float eased = 1F - (1F - pop) * (1F - pop);
        float bounce = emotion == NpcEmotion.ALERT
                ? 0.08F * clamp(1F - Math.abs(age - 2F) / 2F) : 0F;
        return 0.82F + 0.22F * eased - 0.04F * settle + bounce;
    }

    static float rise(float age) {
        return clamp(age / 2F) * 0.035F;
    }

    static float opacity(float age, int duration, double distanceSquared) {
        float fadeIn = clamp(age / 1.25F);
        float stepOpacity = duration <= 0 ? 1F : age >= duration ? 0F
                : age >= 2 * NpcEmotion.OPACITY_STEP_TICKS ? 0.5F
                : age >= NpcEmotion.OPACITY_STEP_TICKS ? 0.75F : 1F;
        float range = clamp((MAX_DISTANCE - (float) Math.sqrt(distanceSquared)) / (MAX_DISTANCE - FADE_DISTANCE));
        return fadeIn * stepOpacity * range;
    }

    private static float clamp(float x) {
        return Math.max(0F, Math.min(1F, x));
    }

    private NpcEmotionAnimation() {}
}
