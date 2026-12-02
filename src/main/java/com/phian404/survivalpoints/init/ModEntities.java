package com.phian404.survivalpoints.init;

import com.phian404.survivalpoints.SurvivalPointsMod;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.BaseSurvivorNpcEntity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * Регистрация типов сущностей.
 *
 * <p>Единственное место, где регистрируется страж. Раньше такая же регистрация
 * была ещё и в {@code SurvivalPointsMod} — под тем же именем
 * {@code survivalpoints:base_guardian}. Из-за этого выживал только один из
 * вариантов, а какой именно — зависело от порядка загрузки классов.
 *
 * <p>Размер 0.6 x 1.8 совпадает с PLAYER-моделью, которая используется
 * в рендерере стража. Яйца призыва — в {@link ModItems}: это предметы.
 */
public final class ModEntities {

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, SurvivalPointsMod.MOD_ID);

    public static final RegistryObject<EntityType<BaseGuardianEntity>> BASE_GUARDIAN =
            ENTITY_TYPES.register("base_guardian", () ->
                    EntityType.Builder.of(BaseGuardianEntity::new, MobCategory.CREATURE)
                            .sized(0.6F, 1.8F)
                            .clientTrackingRange(8)
                            .build("survivalpoints:base_guardian")
            );

    public static final RegistryObject<EntityType<BaseSurvivorNpcEntity>> BASE_SURVIVOR =
            ENTITY_TYPES.register("base_survivor", () ->
                    EntityType.Builder.of(BaseSurvivorNpcEntity::new, MobCategory.CREATURE)
                            .sized(0.6F, 1.8F)
                            .clientTrackingRange(8)
                            .build("survivalpoints:base_survivor")
            );

    private ModEntities() {
    }
}
