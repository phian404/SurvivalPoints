package com.phian404.survivalpoints.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.phian404.survivalpoints.camp.emotion.NpcEmotion;
import com.phian404.survivalpoints.entity.BaseSurvivorEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

import static com.phian404.survivalpoints.client.render.NpcEmotionAnimation.*;

/** Один короткий, обращённый к камере и закрываемый миром значок над NPC. */
final class NpcEmotionBillboard {
    private static final RenderType LAYER = RenderType.entityTranslucent(
            new ResourceLocation("survivalpoints", "textures/gui/npc_emotions.png"));
    private static final float BLOCKS_PER_PIXEL = 0.03F; // 24 visible pixels = 0.72 blocks

    static void render(BaseSurvivorEntity npc, float partial, PoseStack pose,
                       MultiBufferSource buffers, boolean hasNameplate) {
        // Правило Nameplates также исключает отрисовку в трёхмерном предпросмотре диалога.
        if (!npc.isAlive() || !Nameplates.withinRange(npc)) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || npc.isInvisibleTo(player)) return;
        NpcEmotion emotion = npc.getCampEmotion();
        if (emotion == NpcEmotion.NONE) return;

        double distanceSquared = npc.distanceToSqr(player);
        if (distanceSquared >= MAX_DISTANCE * MAX_DISTANCE) return;
        float age = NpcEmotion.ageTicks(npc.level().getGameTime(), npc.getCampEmotionStartTick()) + partial;
        int alpha = Math.round(255F * opacity(age, emotion.durationTicks(), distanceSquared));
        if (alpha <= 0) return;

        float height = npc.getBbHeight();
        float anchor = height * npc.getScale() + 0.20F;
        // Отводим нижнюю границу облачка выше ванильной строки имени.
        if (hasNameplate) anchor = Math.max(anchor, height + 0.64F);
        pose.pushPose();
        try {
            pose.translate(0F, anchor + rise(age), 0F);
            pose.mulPose(Minecraft.getInstance().getEntityRenderDispatcher().cameraOrientation());
            float pixel = BLOCKS_PER_PIXEL * scale(emotion, age);
            pose.scale(-pixel, -pixel, pixel);

            PoseStack.Pose transform = pose.last();
            float u0 = 0F;
            float u1 = 1F;
            float v0 = frame(emotion, age) * (float) FRAME_HEIGHT / ATLAS_HEIGHT;
            float v1 = v0 + (float) FRAME_HEIGHT / ATLAS_HEIGHT;
            float left = -FRAME_WIDTH / 2F, right = FRAME_WIDTH / 2F;
            VertexConsumer vertices = buffers.getBuffer(LAYER);
            vertex(vertices, transform, left, 0F, u0, v1, alpha);
            vertex(vertices, transform, right, 0F, u1, v1, alpha);
            vertex(vertices, transform, right, -FRAME_HEIGHT, u1, v0, alpha);
            vertex(vertices, transform, left, -FRAME_HEIGHT, u0, v0, alpha);
        } finally {
            pose.popPose();
        }
    }

    private static void vertex(VertexConsumer vertices, PoseStack.Pose pose,
                               float x, float y, float u, float v, int alpha) {
        vertices.vertex(pose.pose(), x, y, 0F)
                .color(255, 255, 255, alpha)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT)
                .normal(pose.normal(), 0F, 0F, 1F)
                .endVertex();
    }

    private NpcEmotionBillboard() {}
}
