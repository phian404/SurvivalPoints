package com.phian404.survivalpoints.client;

import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Quaternionf;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SwordItem;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.ai.NpcGuns;

public class CustomWeaponLayer<T extends LivingEntity, M extends HumanoidModel<T>> extends RenderLayer<T, M> {

    private int lastDrawTraceTick = -1;

    public CustomWeaponLayer(RenderLayerParent<T, M> renderer) {
        super(renderer);
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffer, int packedLight, T entity, float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        ItemStack itemstack = entity.getMainHandItem();

        if (!itemstack.isEmpty()) {
            M model = this.getParentModel();

            // Снимок в момент отрисовки: тот же model=, что и в [SP-POSE],
            // показывает, доехала ли поза прицела до слоя оружия. Одна строка
            // на 10 тиков сущности, не на кадр.
            if (entity.tickCount % 10 == 0 && this.lastDrawTraceTick != entity.tickCount) {
                this.lastDrawTraceTick = entity.tickCount;
                com.mojang.logging.LogUtils.getLogger().info(
                        "[SP-DRAW] g{} model={} item={} right=({},{},{}) left=({},{},{})",
                        entity.getId(), System.identityHashCode(model), itemstack.getItem(),
                        String.format(java.util.Locale.ROOT, "%.3f", model.rightArm.xRot),
                        String.format(java.util.Locale.ROOT, "%.3f", model.rightArm.yRot),
                        String.format(java.util.Locale.ROOT, "%.3f", model.rightArm.zRot),
                        String.format(java.util.Locale.ROOT, "%.3f", model.leftArm.xRot),
                        String.format(java.util.Locale.ROOT, "%.3f", model.leftArm.yRot),
                        String.format(java.util.Locale.ROOT, "%.3f", model.leftArm.zRot));
            }

            poseStack.pushPose();
            model.rightArm.translateAndRotate(poseStack);

            boolean isSword = itemstack.getItem() instanceof SwordItem;
            if (NpcGuns.isGun(itemstack)) {
                // ОРУЖИЕ TACZ: модели мода рассчитаны на ванильную цепочку
                // ItemInHandLayer — доворот кисти (X -90°, Y 180°) и смещение
                // в ладонь. Без неё ствол стоит вертикально перед лицом.
                poseStack.translate(1.0D / 16.0D, 0.125D, 0.0D);
                poseStack.mulPose(new Quaternionf().rotationX((float) Math.toRadians(-90)));
                poseStack.mulPose(new Quaternionf().rotationY((float) Math.toRadians(180)));
                poseStack.translate(1.0D / 16.0D, 0.125D, -0.625D);
            } else if (isSword) {
                // МЕЧ: Смещаем вниз к кисти (увеличиваем Y) и центрируем
                poseStack.translate(-0.05D, 0.4D, -0.10D); // <-- ИЗМЕНЕНО ЗДЕСЬ
                poseStack.mulPose(new Quaternionf().rotationX((float) Math.toRadians(-85)));
                poseStack.mulPose(new Quaternionf().rotationZ((float) Math.toRadians(0)));
            } else if (itemstack.is(Items.BREAD)) {
                // ХЛЕБ (еда): нейтральная поза в кисти, без поворотов арбалета.
                // Раньше хлеб попадал в ветку арбалета (не меч) и рисовался
                // с rotationZ(35°)+rotationX(90°) и scale(0.8) — «мини-арбалет».
                poseStack.translate(-0.1D, 0.55D, -0.10D);
                poseStack.mulPose(new Quaternionf().rotationX((float) Math.toRadians(90)));
                poseStack.mulPose(new Quaternionf().rotationZ((float) Math.toRadians(180)));
            } else {
                // АРБАЛЕТ: Используем более стабильные значения
                boolean isCharged = false;
                if (entity instanceof BaseGuardianEntity guardianEntity) {
                    isCharged = guardianEntity.isCharging();
                } else {
                    isCharged = itemstack.getTag() != null && itemstack.getTag().getBoolean("Charged");
                }

                float chargeOffset = isCharged ? -0.05F : 0.0F;
                
                // Проверенные координаты для арбалета
                poseStack.translate(-0.1D, 0.6D + chargeOffset, -0.15D);
                poseStack.mulPose(new Quaternionf().rotationZ((float) Math.toRadians(35)));
                poseStack.mulPose(new Quaternionf().rotationX((float) Math.toRadians(90)));
                poseStack.scale(0.8F, 0.8F, 0.8F);
            }

            // Контекст отображения фиксирован: оружие всегда в правой руке.
            // Один и тот же контекст нужен и для выборки модели, и для seed.
            ItemDisplayContext displayContext = ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;

            // Во время зарядки рисуем ТОЛЬКО ванильную pulling-модель арбалета
            // (crossbow_pulling_0/1/2): в ней тетива уже натянута. Стадию
            // выбираем по синхронизированному прогрессу. Обычную модель
            // арбалета в этот момент не рисуем, чтобы не накладывать её поверх.
            boolean charging = entity instanceof BaseGuardianEntity guardianEntity
                    && guardianEntity.isCharging();
            if (charging) {
                float progress = Mth.clamp(
                        ((BaseGuardianEntity) entity).getCrossbowChargeProgress(), 0.0F, 1.0F);
                String stage;
                if (progress < 0.33F) {
                    stage = "crossbow_pulling_0";
                } else if (progress < 0.66F) {
                    stage = "crossbow_pulling_1";
                } else {
                    stage = "crossbow_pulling_2";
                }

                ModelManager modelManager = Minecraft.getInstance().getModelManager();
                BakedModel pullingModel = modelManager.getModel(
                        ModelResourceLocation.vanilla(stage, "inventory"));
                // Overlay: NO_OVERLAY, а не FULL_BRIGHT. FULL_BRIGHT — это
                // координаты света, а не overlay; в слоте overlay он даёт
                // u=15, v=15 и попадает в полупрозрачную строку текстуры
                // урона. Шейдерпаки (Oculus/Iris) читают overlay как данные
                // эффектов, поэтому оружие начинало мигать/чернеть.
                Minecraft.getInstance().getItemRenderer().render(
                        itemstack,
                        displayContext,
                        false,
                        poseStack,
                        buffer,
                        packedLight,
                        OverlayTexture.NO_OVERLAY,
                        pullingModel
                );
            } else {
                // Обычная модель арбалета (или меча) вне зарядки.
                //
                // Ванильный ItemInHandRenderer.renderItem — единственный путь,
                // который сам подставляет OverlayTexture.NO_OVERLAY и seed
                // entity.getId() + displayContext.ordinal(), а также передаёт
                // сущность в ItemRenderer.getModel. Любая ручная комбинация
                // аргументов renderStatic расходится с этим контрактом и
                // ломает слой шейдеров Oculus.
                Minecraft.getInstance().getEntityRenderDispatcher()
                        .getItemInHandRenderer()
                        .renderItem(entity, itemstack, displayContext, false,
                                poseStack, buffer, packedLight);
            }

            poseStack.popPose();
        }
    }
}

