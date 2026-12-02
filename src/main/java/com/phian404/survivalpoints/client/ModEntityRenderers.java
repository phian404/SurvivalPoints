package com.phian404.survivalpoints.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.BaseSurvivorEntity;
import com.phian404.survivalpoints.entity.BaseSurvivorNpcEntity;
import com.phian404.survivalpoints.entity.SurvivorSkin;
import com.phian404.survivalpoints.entity.ai.NpcGuns;
import com.phian404.survivalpoints.entity.role.SurvivorGender;
import com.phian404.survivalpoints.init.GuardianTuning;
import com.phian404.survivalpoints.init.ModEntities;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Quaternionf;

@Mod.EventBusSubscriber(modid = "survivalpoints", bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class ModEntityRenderers {

    /**
     * Квадрат радиуса, в пределах которого рисуется имя NPC (16 блоков).
     *
     * <p>Проверка выполняется в {@code shouldShowName} рендерера, то есть на
     * клиенте и относительно локального игрока. Поэтому каждый игрок видит
     * имена по своему расстоянию, без серверной синхронизации и без тика на
     * каждую сущность.
     */
    private static final double NAME_VISIBLE_RADIUS_SQR = 16.0 * 16.0;

    /**
     * Общее условие показа имени: ванильные правила плюс дистанция до игрока.
     *
     * <p>{@code super.shouldShowName} сохраняет штатные условия (имя задано,
     * {@code CustomNameVisible} включён, подсказка по прицелу), а расстояние
     * только сужает их.
     */
    /**
     * Render type cutout для блоков с прозрачными текстурами (ворота, секции
     * ограждений). Без этого прозрачные пиксели рендерятся чёрными.
     */
    @SubscribeEvent
    public static void onClientSetup(net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent event) {
        // TACZ необязателен: клиентские обработчики его событий регистрируем только при наличии мода.
        if (net.minecraftforge.fml.ModList.get().isLoaded("tacz")) {
            event.enqueueWork(NpcReloadClientEvents::register);
        }

        net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                com.phian404.survivalpoints.init.ModBlocks.CAMP_GATE.get(),
                net.minecraft.client.renderer.RenderType.cutout());

        // Модульные ограждения (спека v1.1.7-final, D-14):
        // wire, mesh и sheet — cutout: в их текстурах есть прозрачные пиксели.
        // При solid-рендере альфа игнорируется и прозрачные пиксели становятся чёрными.
        net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                com.phian404.survivalpoints.init.ModBlocks.WIRE_SECTION.get(),
                net.minecraft.client.renderer.RenderType.cutout());
        net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                com.phian404.survivalpoints.init.ModBlocks.MESH_SECTION.get(),
                net.minecraft.client.renderer.RenderType.cutout());
        net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                com.phian404.survivalpoints.init.ModBlocks.SHEET_SECTION.get(),
                net.minecraft.client.renderer.RenderType.cutout());

        // Ржавые вариации материалов — те же geometry/альфа-требования, cutout.
        net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                com.phian404.survivalpoints.init.ModBlocks.RUSTED_MESH_0.get(),
                net.minecraft.client.renderer.RenderType.cutout());
        net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                com.phian404.survivalpoints.init.ModBlocks.RUSTED_MESH_1.get(),
                net.minecraft.client.renderer.RenderType.cutout());
        net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                com.phian404.survivalpoints.init.ModBlocks.RUSTED_SHEET_0.get(),
                net.minecraft.client.renderer.RenderType.cutout());
        net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                com.phian404.survivalpoints.init.ModBlocks.RUSTED_SHEET_1.get(),
                net.minecraft.client.renderer.RenderType.cutout());
        net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                com.phian404.survivalpoints.init.ModBlocks.RUSTED_WIRE_0.get(),
                net.minecraft.client.renderer.RenderType.cutout());
        net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                com.phian404.survivalpoints.init.ModBlocks.RUSTED_WIRE_1.get(),
                net.minecraft.client.renderer.RenderType.cutout());
    }

    private static boolean shouldShowNameWithinRange(BaseSurvivorEntity entity) {
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null && entity.distanceToSqr(player) <= NAME_VISIBLE_RADIUS_SQR;
    }

    @SubscribeEvent
    public static void registerEntityRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.BASE_GUARDIAN.get(), context -> {
            
            // Две геометрии модели: WIDE (Steve, руки 4px) и SLIM (Alex, руки 3px).
            // Выбор делается в render() по полу сущности. Слои свои, а не
            // ModelLayers.PLAYER/PLAYER_SLIM: к ванильному мешу добавлен
            // клиновидный выступ торса (см. SurvivorBodyModel).
            //
            // Массив, а не две локальные переменные: геометрия выбирается по полу
            // в render(). Параметры выступа — константы (SurvivorChestTuning),
            // поэтому модели строятся один раз при регистрации рендерера.
            GuardianModel[] models = new GuardianModel[]{
                    new GuardianModel(SurvivorBodyModel.chestLayer(false).bakeRoot()),
                    new GuardianModel(SurvivorBodyModel.chestLayer(true).bakeRoot())
            };

            MobRenderer<BaseGuardianEntity, HumanoidModel<BaseGuardianEntity>> renderer =
                new MobRenderer<>(context, models[0], 0.5F) {
                    // setupRotations removed to restore interpolation

                    /** Имя рисуется только в радиусе 16 блоков от игрока. */
                    @Override
                    protected boolean shouldShowName(BaseGuardianEntity entity) {
                        return super.shouldShowName(entity)
                                && shouldShowNameWithinRange(entity);
                    }

                    /**
                     * Индивидуальный рост стража.
                     *
                     * <p>{@code LivingEntityRenderer.render} вызывает этот метод
                     * внутри {@code pushPose()}, до отрисовки модели и слоёв,
                     * поэтому тело, броня, оружие ({@link CustomWeaponLayer}) и
                     * тень масштабируются согласованно. Хитбокс сущности при
                     * этом не меняется — это осознанно.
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
                            float headOffset = net.minecraft.util.Mth.clamp(
                                    net.minecraft.util.Mth.wrapDegrees(entity.getSyncedHeadYaw() - bodyYaw),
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
                            float headOffset = net.minecraft.util.Mth.clamp(
                                    net.minecraft.util.Mth.wrapDegrees(entity.getYHeadRot() - bodyYaw),
                                    -GuardianTuning.MAX_HEAD_YAW_OFFSET,
                                    GuardianTuning.MAX_HEAD_YAW_OFFSET);
                            entity.yHeadRot = bodyYaw + headOffset;
                        }

                        // Анимацию удара теперь рисует ванильная HumanoidModel:
                        // ближний бой ведёт ванильный MeleeAttackGoal, он дёргает
                        // mob.swing(), и рука заносится штатным setupAttackAnimation.
                        super.render(entity, entityYaw, partialTicks, pose, buffer, packedLight);
                    }
                };

            // Броня рисуется до оружия, как в ванильном PlayerRenderer, поэтому
            // арбалет/меч остаются поверх нагрудника. Один слой покрывает оба
            // пола: ваниль использует один LayerDefinition для SLIM и WIDE брони
            // (ModelLayers.PLAYER_SLIM_INNER_ARMOR == PLAYER_INNER_ARMOR).
            renderer.addLayer(new HumanoidArmorLayer<>(renderer,
                    new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                    new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                    context.getModelManager()));
            renderer.addLayer(new CustomWeaponLayer<>(renderer));
            
            return renderer;
        });

        // Базовый выживший: та же гуманоидная модель, но пассивное поведение.
        event.registerEntityRenderer(ModEntities.BASE_SURVIVOR.get(), context -> {
            SurvivorModel[] models = new SurvivorModel[]{
                    new SurvivorModel(SurvivorBodyModel.chestLayer(false).bakeRoot()),
                    new SurvivorModel(SurvivorBodyModel.chestLayer(true).bakeRoot())
            };
            MobRenderer<BaseSurvivorNpcEntity, HumanoidModel<BaseSurvivorNpcEntity>> renderer =
                    new MobRenderer<>(context, models[0], 0.5F) {
                        /** Имя рисуется только в радиусе 16 блоков от игрока. */
                        @Override
                        protected boolean shouldShowName(BaseSurvivorNpcEntity entity) {
                            return super.shouldShowName(entity)
                                    && shouldShowNameWithinRange(entity);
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
                        }
                    };
            // Мирному NPC броня нужна так же, как стражу: игрок может надеть
            // на него нагрудник. Порядок тот же — броня под оружием.
            renderer.addLayer(new HumanoidArmorLayer<>(renderer,
                    new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                    new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                    context.getModelManager()));
            // Предмет в руке мирного NPC рисует ванильный слой: модель уже
            // ArmedModel, а экипировка мобов синхронизируется ServerEntity.
            renderer.addLayer(new ItemInHandLayer<>(renderer, context.getItemInHandRenderer()));
            return renderer;
        });
    }

    /** Модель базового выжившего: без боевых поз стража. */
    public static class SurvivorModel extends SurvivorBodyModel<BaseSurvivorNpcEntity> {

        public SurvivorModel(net.minecraft.client.model.geom.ModelPart root) {
            super(root);
        }
    }

    /**
     * Регистрирует ванильные pulling-модели арбалета как дополнительные модели.
     * Без этого ModelManager.getModel() для них возвращает missing-model
     * (куб с ошибочной текстурой), хотя сами модели существуют в ваниле.
     */
    @SubscribeEvent
    public static void registerAdditionalModels(ModelEvent.RegisterAdditional event) {
        event.register(net.minecraft.client.resources.model.ModelResourceLocation.vanilla("crossbow_pulling_0", "inventory"));
        event.register(net.minecraft.client.resources.model.ModelResourceLocation.vanilla("crossbow_pulling_1", "inventory"));
        event.register(net.minecraft.client.resources.model.ModelResourceLocation.vanilla("crossbow_pulling_2", "inventory"));
    }

    /**
     * TaCZ gun packs expose their third-person arm poses as resource JSON.
     * The native aim-pose reader is independent of the optional PlayerAnimator mod.
     */
    @SubscribeEvent
    public static void registerReloadListeners(RegisterClientReloadListenersEvent event) {
        if (net.minecraftforge.fml.ModList.get().isLoaded("tacz")) {
            // Guardian aiming reads gun-pack arm transforms without linking PlayerAnimator.
            event.registerReloadListener(NativeGunAimPose.get());
            // Legacy action/locomotion clips remain available only while the optional
            // PlayerAnimator integration is installed.
            if (net.minecraftforge.fml.ModList.get().isLoaded("playeranimator")) {
                event.registerReloadListener(NpcReloadAnimationAssets.get());
            }
        }
    }

    // GuardianModel class definition
    private static void turnArmWithTorso(net.minecraft.client.model.geom.ModelPart part, float turn) {
        if (turn == 0.0F) {
            return;
        }
        float cos = net.minecraft.util.Mth.cos(turn);
        float sin = net.minecraft.util.Mth.sin(turn);
        float x = part.x;
        float z = part.z;
        part.x = x * cos + z * sin;
        part.z = -x * sin + z * cos;
        float cx = net.minecraft.util.Mth.cos(part.xRot);
        float sx = net.minecraft.util.Mth.sin(part.xRot);
        float cy = net.minecraft.util.Mth.cos(part.yRot);
        float sy = net.minecraft.util.Mth.sin(part.yRot);
        float cz = net.minecraft.util.Mth.cos(part.zRot);
        float sz = net.minecraft.util.Mth.sin(part.zRot);
        float m00 = cz * cy;
        float m01 = cz * sy * sx - sz * cx;
        float m02 = cz * sy * cx + sz * sx;
        float m10 = sz * cy;
        float m20 = -sy;
        float m21 = cy * sx;
        float m22 = cy * cx;
        float n00 = cos * m00 + sin * m20;
        float n20 = -sin * m00 + cos * m20;
        float n21 = -sin * m01 + cos * m21;
        float n22 = -sin * m02 + cos * m22;
        part.yRot = (float) Math.asin(net.minecraft.util.Mth.clamp(-n20, -1.0F, 1.0F));
        part.zRot = (float) Math.atan2(m10, n00);
        part.xRot = (float) Math.atan2(n21, n22);
    }

    public static class GuardianModel extends SurvivorBodyModel<BaseGuardianEntity> {

        public GuardianModel(net.minecraft.client.model.geom.ModelPart root) {
            super(root);
        }

        @Override
        protected boolean deferWeaponAimToSubclass(BaseGuardianEntity entity) {
            // The final native aim pose must be applied after guardian overlays.
            return GuardianAnimation.usesNativeBackend(entity);
        }

        @Override
        public void setupAnim(BaseGuardianEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
            // Рендерер переиспользует по одному экземпляру модели на каждую
            // геометрию (WIDE/SLIM) для всех стражей соответствующего пола.
            // PlayerAnimator меняет не только углы, но и позиции ModelPart;
            // без возврата к baked pose смещения переживают следующий кадр и
            // даже попадают в следующего NPC того же пола.
            this.head.resetPose();
            this.hat.resetPose();
            this.body.resetPose();
            this.rightArm.resetPose();
            this.leftArm.resetPose();
            this.rightLeg.resetPose();
            this.leftLeg.resetPose();

            // Поза арбалета определяется предметом в руке, а не состоянием:
            // предмет доступен клиенту и не зависит от синхронизации enum.
            boolean currentCharging = entity.isCharging();
            boolean currentEating = entity.getMainHandItem().is(net.minecraft.world.item.Items.BREAD);
            boolean holdingCrossbow = entity.getMainHandItem().is(net.minecraft.world.item.Items.CROSSBOW);

            float chargeProgress = entity.getCrossbowChargeProgress();
            if (holdingCrossbow && !currentEating) {
                if (currentCharging) {
                    this.rightArmPose = net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY;
                    this.leftArmPose = net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY;
                } else {
                    this.rightArmPose = net.minecraft.client.model.HumanoidModel.ArmPose.CROSSBOW_HOLD;
                    this.leftArmPose = net.minecraft.client.model.HumanoidModel.ArmPose.CROSSBOW_HOLD;
                }
            } else {
                this.rightArmPose = net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY;
                this.leftArmPose = net.minecraft.client.model.HumanoidModel.ArmPose.EMPTY;
            }

            super.setupAnim(entity, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);
            if (currentCharging && !currentEating && holdingCrossbow) {
                // Повторяем ванильный animateCrossbowCharge для праворукой позы,
                // используя chargeProgress стража вместо getTicksUsingItem() игрока.
                float progress = net.minecraft.util.Mth.clamp(chargeProgress, 0.0F, 1.0F);
                float baseArmX = -0.97079635F;

                this.rightArm.xRot = baseArmX;
                this.rightArm.yRot = -0.8F;
                this.leftArm.xRot = net.minecraft.util.Mth.lerp(progress, baseArmX, (float) (-Math.PI / 2));
                this.leftArm.yRot = net.minecraft.util.Mth.lerp(progress, 0.4F, 0.85F);
            }
            if (currentEating) {
                this.rightArm.xRot = 0.0F;
                this.rightArm.yRot = 0.0F;
                this.rightArm.zRot = 0.0F;
                this.leftArm.xRot = 0.0F;
                this.leftArm.yRot = 0.0F;
                this.leftArm.zRot = 0.0F;
            }

            // Prefer the real gun-pack PlayerAnimator clip. It is applied after the
            // vanilla/TaCZ pose has been calculated. The procedural pose remains a
            // fallback when PlayerAnimator or this weapon's reload_upper clip is absent.
            if (!currentEating) {
                GuardianAnimation.apply(entity, this, Minecraft.getInstance().getFrameTime());
            }
            // The PlayerAnimator adapter applies locomotion every frame, so its
            // return value must not suppress the independent reload overlay.
            // Keep the proven procedural reload pose layered over the base/action
            // animation until the synchronized TaCZ reload state finishes.
            float reloadWeight = 0.0F;
            // В PlayerAnimator-режиме руки на время перезарядки ведёт клип
            // reload_upper: процедурный оверлей уступает ему, иначе он
            // перезаписывает повороты рук каждый кадр. Без клипа и в native
            // оверлей работает как раньше.
            boolean reloadClipOwnsArms = GuardianAnimation.reloadClipOwnsArms(entity);
            if (!currentEating && !reloadClipOwnsArms
                    && com.phian404.survivalpoints.entity.ai.NpcGuns.isGun(entity.getMainHandItem())) {
                NpcReloadAnimation.Pose reloadPose = NpcReloadAnimation.getPose(
                        entity, Minecraft.getInstance().getFrameTime());
                float weight = reloadPose.weight();
                reloadWeight = weight;
                if (weight > 0.001F) {
                    float t = reloadPose.elapsedTicks();
                    float lower = net.minecraft.util.Mth.clamp(t / 5.0F, 0.0F, 1.0F);
                    lower = lower * lower * (3.0F - 2.0F * lower);

                    // Правая рука удерживает оружие, но опускает его для перезарядки.
                    float rightX = net.minecraft.util.Mth.lerp(lower, this.rightArm.xRot, -0.92F);
                    float rightY = net.minecraft.util.Mth.lerp(lower, this.rightArm.yRot, -0.18F);

                    float leftX;
                    float leftY;
                    float leftZ;
                    if (t < 5.0F) {
                        float p = smoothReloadStep(t, 0.0F, 5.0F);
                        leftX = net.minecraft.util.Mth.lerp(p, this.leftArm.xRot, -1.02F);
                        leftY = net.minecraft.util.Mth.lerp(p, this.leftArm.yRot, 0.92F);
                        leftZ = net.minecraft.util.Mth.lerp(p, this.leftArm.zRot, -0.12F);
                    } else if (t < 12.0F) {
                        // Рука сходит с цевья и тянется к магазину.
                        float p = smoothReloadStep(t, 5.0F, 12.0F);
                        leftX = net.minecraft.util.Mth.lerp(p, -1.02F, -0.18F);
                        leftY = net.minecraft.util.Mth.lerp(p, 0.92F, 1.08F);
                        leftZ = net.minecraft.util.Mth.lerp(p, -0.12F, -0.30F);
                    } else if (t < 18.0F) {
                        // Извлечение магазина.
                        float p = smoothReloadStep(t, 12.0F, 18.0F);
                        leftX = net.minecraft.util.Mth.lerp(p, -0.18F, -0.72F);
                        leftY = net.minecraft.util.Mth.lerp(p, 1.08F, 0.98F);
                        leftZ = net.minecraft.util.Mth.lerp(p, -0.30F, -0.18F);
                    } else if (t < 25.0F) {
                        // Вставка нового магазина.
                        float p = smoothReloadStep(t, 18.0F, 25.0F);
                        leftX = net.minecraft.util.Mth.lerp(p, -0.72F, -0.92F);
                        leftY = net.minecraft.util.Mth.lerp(p, 0.98F, 0.72F);
                        leftZ = net.minecraft.util.Mth.lerp(p, -0.18F, 0.12F);
                    } else if (t < 31.0F) {
                        // Движение к затвору / рукояти взведения.
                        float p = smoothReloadStep(t, 25.0F, 31.0F);
                        leftX = net.minecraft.util.Mth.lerp(p, -0.92F, -1.18F);
                        leftY = net.minecraft.util.Mth.lerp(p, 0.72F, 0.40F);
                        leftZ = net.minecraft.util.Mth.lerp(p, 0.12F, 0.22F);
                    } else if (t < 39.0F) {
                        // Возврат руки на цевьё.
                        float p = smoothReloadStep(t, 31.0F, 39.0F);
                        leftX = net.minecraft.util.Mth.lerp(p, -1.18F, -1.40F);
                        leftY = net.minecraft.util.Mth.lerp(p, 0.40F, 0.80F);
                        leftZ = net.minecraft.util.Mth.lerp(p, 0.22F, 0.0F);
                    } else {
                        // Если конкретное оружие перезаряжается дольше, NPC
                        // удерживает оружие в опущенной готовой стойке до события TACZ.
                        leftX = -1.40F;
                        leftY = 0.80F;
                        leftZ = 0.0F;
                    }

                    if (t >= 8.0F && t <= 25.0F) {
                        leftX += net.minecraft.util.Mth.sin(t * 0.65F) * 0.035F;
                    }

                    this.rightArm.xRot = net.minecraft.util.Mth.lerp(weight, this.rightArm.xRot, rightX);
                    this.rightArm.yRot = net.minecraft.util.Mth.lerp(weight, this.rightArm.yRot, rightY);
                    this.leftArm.xRot = net.minecraft.util.Mth.lerp(weight, this.leftArm.xRot, leftX);
                    this.leftArm.yRot = net.minecraft.util.Mth.lerp(weight, this.leftArm.yRot, leftY);
                    this.leftArm.zRot = net.minecraft.util.Mth.lerp(weight, this.leftArm.zRot, leftZ);
                }
            }

            // Прицел применяется последним, но уступает клипу перезарядки:
            // пока он играет, руки принадлежат ему, а прицел возвращается сразу
            // после — иначе анимация перезарядки не видна.
            //
            // Владелец рук задаётся контрактом, а не backend'ом: для оружия TACZ
            // руки каждый кадр ставит сам TaCZ (HumanoidModelMixin → InnerThirdPersonManager),
            // и наша поза лишь перезаписывает его прицеливание стойкой удержания.
            // Поэтому при оружии TaCZ процедурный прицел не применяется; безоружный
            // страж и остальные предметы идут прежним путём.
            if (!currentEating && reloadWeight <= 0.001F && GuardianAnimation.usesNativeBackend(entity)
                    && !NpcGuns.isGun(entity.getMainHandItem())) {
                applyWeaponAim(entity, netHeadYaw, headPitch);
            }

            boolean nativeGunPose = GuardianAnimation.usesNativeBackend(entity);
            boolean weaponPoseActive = entity.isWeaponRaised()
                    || NpcGuns.isReloading(entity);

            // Native aiming first uses the gun pack's aim_upper arm pose.
            // TaCZ's own third-person animation is retained as a fallback.
            if (!currentEating && weaponPoseActive && reloadWeight <= 0.001F
                    && !reloadClipOwnsArms && nativeGunPose
                    && NpcGuns.isGun(entity.getMainHandItem())) {
                // Prefer the gun pack's original aim_upper arm pivots/rotations,
                // re-applied by the native renderer without PlayerAnimator classes.
                // Keep TaCZ's native pose as a fallback for packs without aim_upper.
                float aimHeadPitch = this.head.xRot;
                boolean gunPackAimApplied = entity.isWeaponRaised()
                        && NativeGunAimPose.apply(entity, this);
                if (gunPackAimApplied) {
                    // Match PlayerAnimatorBackend's aim path: apply the gun-pack
                    // arm/grip pose first, then carry the current head pitch into
                    // both shoulders so the weapon follows vertical target aim.
                    this.rightArm.xRot += aimHeadPitch;
                    this.leftArm.xRot += aimHeadPitch;
                } else {
                    TaCZAimPose.apply(entity, this, Minecraft.getInstance().getFrameTime());
                }

            }

            // Apply the native body-yaw correction to the selected native arm pose.
            // The rigid arm transform preserves the gun-pack hand/grip alignment.
            if (weaponPoseActive && nativeGunPose && NpcGuns.isGun(entity.getMainHandItem())) {
                float headLimit = GuardianTuning.MAX_HEAD_YAW_OFFSET * net.minecraft.util.Mth.DEG_TO_RAD;
                float wrappedHeadYaw = net.minecraft.util.Mth.wrapDegrees(
                        this.head.yRot * net.minecraft.util.Mth.RAD_TO_DEG) * net.minecraft.util.Mth.DEG_TO_RAD;
                float clampedHeadYaw = net.minecraft.util.Mth.clamp(wrappedHeadYaw, -headLimit, headLimit);
                float armTurn = clampedHeadYaw - wrappedHeadYaw;
                this.head.yRot = clampedHeadYaw;
                if (armTurn != 0.0F) {
                    this.rightArm.yRot += armTurn;
                    this.leftArm.yRot += armTurn;
                }

                float torsoTurn = net.minecraft.util.Mth.clamp(
                        clampedHeadYaw * GuardianTuning.TORSO_FOLLOW_SHARE,
                        -GuardianTuning.MAX_TORSO_YAW_OFFSET * net.minecraft.util.Mth.DEG_TO_RAD,
                        GuardianTuning.MAX_TORSO_YAW_OFFSET * net.minecraft.util.Mth.DEG_TO_RAD);
                this.body.yRot += torsoTurn;
                // Keep both hands rigidly aligned with the torso turn. Adding
                // only yRot changes the arm's local Euler rotation and makes
                // the support hand drift away from the foregrip at large aim
                // offsets. This is the same matrix-space correction formerly
                // supplied by PlayerAnimatorBackend.
                turnArmWithTorso(this.rightArm, torsoTurn);
                turnArmWithTorso(this.leftArm, torsoTurn);
            }

            // В обычной стойке голова может смотреть в сторону, но руки не должны
            // повторять весь её yaw: иначе оружие проходит сквозь корпус или уходит
            // за спину. Для каждой руки сохраняем собственный offset исходной позы
            // ванильного/TaCZ хвата и ограничиваем только добавку от поворота головы.
            // Боевой прицел, заряд арбалета, перезарядка и еда остаются нетронутыми.
            boolean holdingYawLimitedWeapon = holdingCrossbow || NpcGuns.isGun(entity.getMainHandItem());
            if (holdingYawLimitedWeapon && !currentCharging && !currentEating
                    && !entity.isCombatGoalActive()
                    && !entity.isWeaponRaised() && !entity.isFacingTarget()
                    && !NpcGuns.isReloading(entity) && reloadWeight <= 0.001F) {
                float headYaw = net.minecraft.util.Mth.wrapDegrees(
                        this.head.yRot * net.minecraft.util.Mth.RAD_TO_DEG)
                        * net.minecraft.util.Mth.DEG_TO_RAD;
                float limitedHeadYaw = net.minecraft.util.Mth.clamp(
                        headYaw,
                        -GuardianTuning.NON_COMBAT_WEAPON_ARM_MAX_YAW_OFFSET * net.minecraft.util.Mth.DEG_TO_RAD,
                        GuardianTuning.NON_COMBAT_WEAPON_ARM_MAX_YAW_OFFSET * net.minecraft.util.Mth.DEG_TO_RAD);

                float rightArmYawOffset = this.rightArm.yRot - headYaw;
                this.rightArm.yRot = rightArmYawOffset + limitedHeadYaw;

                float leftArmYawOffset = this.leftArm.yRot - headYaw;
                this.leftArm.yRot = leftArmYawOffset + limitedHeadYaw;
            }

            // Анимацию удара мечом не трогаем: её рисует ванильная
            // HumanoidModel (setupAttackAnimation по LivingEntity.swingAnimation).
        }

        private static float smoothReloadStep(float value, float start, float end) {
            float p = net.minecraft.util.Mth.clamp((value - start) / (end - start), 0.0F, 1.0F);
            return p * p * (3.0F - 2.0F * p);
        }
    }
}

