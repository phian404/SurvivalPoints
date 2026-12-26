package com.phian404.survivalpoints.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.phian404.survivalpoints.client.gun.CustomWeaponLayer;
import com.phian404.survivalpoints.client.model.SurvivorBodyModel;
import com.phian404.survivalpoints.client.model.GuardianModel;
import com.phian404.survivalpoints.config.GuardianTuning;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.SurvivorSkin;
import com.phian404.survivalpoints.entity.role.SurvivorGender;
import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * Рендерер стража.
 *
 * <p>Вынесен из {@code ModEntityRenderers} вместе с комментариями о том, почему
 * курс тела и наклон головы берутся из синхронизированных полей, а геометрия
 * модели выбирается по полу.
 */
public class GuardianRenderer extends MobRenderer<BaseGuardianEntity, HumanoidModel<BaseGuardianEntity>> {

    // Две геометрии модели: WIDE (Steve, руки 4px) и SLIM (Alex, руки 3px).
    // Выбор делается в render() по полу сущности. Слои свои, а не
    // ModelLayers.PLAYER/PLAYER_SLIM: к ванильному мешу добавлен
    // клиновидный выступ торса (см. SurvivorBodyModel).
    //
    // Массив, а не две локальные переменные: геометрия выбирается по полу
    // в render(). Параметры выступа — константы (SurvivorChestTuning),
    // поэтому модели строятся один раз при регистрации рендерера.
    private final GuardianModel[] models;

    public GuardianRenderer(EntityRendererProvider.Context context) {
        super(context, new GuardianModel(SurvivorBodyModel.chestLayer(false).bakeRoot()), 0.5F);
        this.models = new GuardianModel[]{
                (GuardianModel) this.model,
                new GuardianModel(SurvivorBodyModel.chestLayer(true).bakeRoot())
        };

        // Броня рисуется до оружия, как в ванильном PlayerRenderer, поэтому
        // арбалет/меч остаются поверх нагрудника. Один слой покрывает оба
        // пола: ваниль использует один LayerDefinition для SLIM и WIDE брони
        // (ModelLayers.PLAYER_SLIM_INNER_ARMOR == PLAYER_INNER_ARMOR).
        this.addLayer(new HumanoidArmorLayer<>(this,
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                context.getModelManager()));
        this.addLayer(new CustomWeaponLayer<>(this));
    }

    /** Имя рисуется только в радиусе 16 блоков от игрока. */
    @Override
    protected void renderNameTag(BaseGuardianEntity npc, net.minecraft.network.chat.Component name,
                                 PoseStack pose, MultiBufferSource buffer, int light) {
        super.renderNameTag(npc, Nameplates.decorate(npc, name), pose, buffer, light);
    }

    @Override
    protected boolean shouldShowName(BaseGuardianEntity entity) {
        return super.shouldShowName(entity) && Nameplates.withinRange(entity);
    }

    /**
     * Индивидуальный рост стража.
     *
     * <p>{@code LivingEntityRenderer.render} вызывает этот метод внутри
     * {@code pushPose()}, до отрисовки модели и слоёв, поэтому тело, броня,
     * оружие ({@link CustomWeaponLayer}) и тень масштабируются согласованно.
     * Хитбокс сущности при этом не меняется — это осознанно.
     */
    @Override
    protected void scale(BaseGuardianEntity entity, PoseStack pose, float partialTicks) {
        float scale = entity.getScale();
        pose.scale(scale, scale, scale);
    }

    @Override
    public ResourceLocation getTextureLocation(BaseGuardianEntity entity) {
        // Текстура выбирается по синхронизированному индексу скина,
        // поэтому превращённый NPC сохраняет свой внешний вид.
        return SurvivorSkin.textureFor(entity.getSkinIndex());
    }

    /**
     * Тело моба рисуется по {@code yBodyRot}
     * ({@code LivingEntityRenderer.setupRotations}), а эта величина
     * ванильными пакетами НЕ синхронизируется: клиент считает её
     * сам, из направления движения. Поэтому серверный разворот к
     * врагу на клиент не попадал, и страж выглядел развёрнутым
     * боком или спиной, хотя стрелял точно в цель.
     *
     * <p>Курс тела и наклон головы дублируются сервером в
     * {@code SynchedEntityData} — подставляем их здесь. Заодно
     * приравниваем {@code yHeadRot}: клиентский {@code LookControl}
     * (наш гол LookAtPlayerGoal) уводит голову к ближайшему игроку,
     * из-за чего голова доворачивалась отдельно от тела.
     */
    @Override
    public void render(BaseGuardianEntity entity, float entityYaw, float partialTicks,
                       PoseStack pose, MultiBufferSource buffer, int packedLight) {
        // Геометрия выбирается по полу, а не по таблице скинов:
        // пол — источник истины, таблица применяется только при
        // первичном назначении и миграции. Модель подменяется до
        // super.render(), чтобы и тело, и слои (CustomWeaponLayer)
        // использовали актуальную геометрию.
        this.model = entity.getGender() == SurvivorGender.FEMALE ? models[1] : models[0];
        if (entity.isFacingTarget()) {
            // Курс корпуса берём из текущего направления сущности.
            // Синхронизированный yaw головы ограничиваем относительно
            // ИМЕННО этого визуального корпуса: серверный headYaw мог
            // считаться относительно bodyYaw, который не всегда
            // совпадает с getYRot() (например, при переходе в melee).
            entity.yBodyRot = entity.getYRot();
            float bodyYaw = entity.getYRot();
            float headOffset = Mth.clamp(
                    Mth.wrapDegrees(entity.getSyncedHeadYaw() - bodyYaw),
                    -GuardianTuning.MAX_HEAD_YAW_OFFSET,
                    GuardianTuning.MAX_HEAD_YAW_OFFSET);
            entity.yHeadRot = bodyYaw + headOffset;
            entity.setXRot(entity.getSyncedHeadPitch());
        } else {
            // Вне боевого наведения визуальный корпус следует обычному
            // курсу сущности, а голова сохраняет штатное слежение за
            // игроком/целью в пределах ванильного диапазона поворота.
            // Это не даёт yHeadRot уйти на полный оборот при переходе
            // через границу -180/180, но не отключает LookControl.
            entity.yBodyRot = entity.getYRot();
            float bodyYaw = entity.getYRot();
            float headOffset = Mth.clamp(
                    Mth.wrapDegrees(entity.getYHeadRot() - bodyYaw),
                    -GuardianTuning.MAX_HEAD_YAW_OFFSET,
                    GuardianTuning.MAX_HEAD_YAW_OFFSET);
            entity.yHeadRot = bodyYaw + headOffset;
        }

        // Анимацию удара теперь рисует ванильная HumanoidModel:
        // ближний бой ведёт ванильный MeleeAttackGoal, он дёргает
        // mob.swing(), и рука заносится штатным setupAttackAnimation.
        super.render(entity, entityYaw, partialTicks, pose, buffer, packedLight);
        NpcEmotionBillboard.render(entity, partialTicks, pose, buffer, shouldShowName(entity));
    }
}
