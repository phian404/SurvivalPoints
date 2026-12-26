package com.phian404.survivalpoints.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.phian404.survivalpoints.client.model.SurvivorBodyModel;
import com.phian404.survivalpoints.client.model.SurvivorModel;
import com.phian404.survivalpoints.entity.BaseSurvivorNpcEntity;
import com.phian404.survivalpoints.entity.SurvivorSkin;
import com.phian404.survivalpoints.entity.role.SurvivorGender;
import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.resources.ResourceLocation;

/** Рендерер мирного NPC: та же гуманоидная модель, но пассивное поведение. */
public class SurvivorNpcRenderer extends MobRenderer<BaseSurvivorNpcEntity, HumanoidModel<BaseSurvivorNpcEntity>> {

    private final SurvivorModel[] models;

    public SurvivorNpcRenderer(EntityRendererProvider.Context context) {
        super(context, new SurvivorModel(SurvivorBodyModel.chestLayer(false).bakeRoot()), 0.5F);
        this.models = new SurvivorModel[]{
                (SurvivorModel) this.model,
                new SurvivorModel(SurvivorBodyModel.chestLayer(true).bakeRoot())
        };

        // Мирному NPC броня нужна так же, как стражу: игрок может надеть
        // на него нагрудник. Порядок тот же — броня под оружием.
        this.addLayer(new HumanoidArmorLayer<>(this,
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                context.getModelManager()));
        // Предмет в руке мирного NPC рисует ванильный слой: модель уже
        // ArmedModel, а экипировка мобов синхронизируется ServerEntity.
        this.addLayer(new ItemInHandLayer<>(this, context.getItemInHandRenderer()));
    }

    /** Имя рисуется только в радиусе 16 блоков от игрока. */
    @Override
    protected void renderNameTag(BaseSurvivorNpcEntity npc, net.minecraft.network.chat.Component name,
                                 PoseStack pose, MultiBufferSource buffer, int light) {
        super.renderNameTag(npc, Nameplates.decorate(npc, name), pose, buffer, light);
    }

    @Override
    protected boolean shouldShowName(BaseSurvivorNpcEntity entity) {
        return super.shouldShowName(entity) && Nameplates.withinRange(entity);
    }

    /** Индивидуальный рост мирного NPC (см. рендерер стража). */
    @Override
    protected void scale(BaseSurvivorNpcEntity entity, PoseStack pose, float partialTicks) {
        float scale = entity.getScale();
        pose.scale(scale, scale, scale);
    }

    @Override
    public ResourceLocation getTextureLocation(BaseSurvivorNpcEntity entity) {
        return SurvivorSkin.textureFor(entity.getSkinIndex());
    }

    @Override
    public void render(BaseSurvivorNpcEntity entity, float entityYaw, float partialTicks,
                       PoseStack pose, MultiBufferSource buffer, int packedLight) {
        // Геометрия выбирается по полу (источник истины).
        this.model = entity.getGender() == SurvivorGender.FEMALE ? models[1] : models[0];
        super.render(entity, entityYaw, partialTicks, pose, buffer, packedLight);
        NpcEmotionBillboard.render(entity, partialTicks, pose, buffer, shouldShowName(entity));
    }
}
