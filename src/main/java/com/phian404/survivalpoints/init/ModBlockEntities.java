package com.phian404.survivalpoints.init;

import com.phian404.survivalpoints.SurvivalPointsMod;
import com.phian404.survivalpoints.camp.blockentity.CampRadioBlockEntity;
import com.phian404.survivalpoints.camp.blockentity.TentBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** Регистрация блок-сущностей — отдельный реестр, отдельный класс. */
public final class ModBlockEntities {

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, SurvivalPointsMod.MOD_ID);

    public static final RegistryObject<BlockEntityType<CampRadioBlockEntity>> CAMP_RADIO_BE =
            BLOCK_ENTITIES.register("camp_radio", () ->
                    BlockEntityType.Builder.of(CampRadioBlockEntity::new, ModBlocks.CAMP_RADIO.get())
                            .build(null));

    public static final RegistryObject<BlockEntityType<TentBlockEntity>> TENT_BE =
            BLOCK_ENTITIES.register("tent", () ->
                    BlockEntityType.Builder.of(TentBlockEntity::new,
                                    ModBlocks.TENT_BLACK.get(),
                                    ModBlocks.TENT_GREEN.get(),
                                    ModBlocks.TENT_RED.get())
                            .build(null));

    public static void register(IEventBus bus) {
        BLOCK_ENTITIES.register(bus);
    }

    private ModBlockEntities() {
    }
}
