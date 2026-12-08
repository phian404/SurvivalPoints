package com.phian404.survivalpoints.init;

import com.phian404.survivalpoints.SurvivalPointsMod;
import com.phian404.survivalpoints.item.NpcDebugWandItem;
import com.phian404.survivalpoints.item.NpcRoleSwapDebugItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * Регистрация предметов.
 *
 * <p>Блочные предметы держатся здесь, а не в {@link ModBlocks}: блоки и предметы
 * — разные реестры, и смешивание их в одном классе давало перекрёстную
 * зависимость {@code ModEntities -> ModBlocks.ITEMS}.
 *
 * <p>Яйца призыва живут здесь по той же причине: это предметы, а тип сущности
 * передаётся им аргументом.
 */
public final class ModItems {

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, SurvivalPointsMod.MOD_ID);

    public static final RegistryObject<Item> CAMP_RADIO_ITEM =
            ITEMS.register("camp_radio", () -> new BlockItem(ModBlocks.CAMP_RADIO.get(),
                    new Item.Properties()));

    public static final RegistryObject<Item> CAMP_GATE_ITEM =
            ITEMS.register("camp_gate", () -> new BlockItem(ModBlocks.CAMP_GATE.get(),
                    new Item.Properties()));

    public static final RegistryObject<Item> MESH_GATE_ITEM =
            ITEMS.register("mesh_gate", () -> new BlockItem(ModBlocks.MESH_GATE.get(),
                    new Item.Properties()));

    public static final RegistryObject<Item> TENT_BLACK_ITEM =
            ITEMS.register("tent_black", () -> new BlockItem(ModBlocks.TENT_BLACK.get(), new Item.Properties()));
    public static final RegistryObject<Item> TENT_GREEN_ITEM =
            ITEMS.register("tent_green", () -> new BlockItem(ModBlocks.TENT_GREEN.get(), new Item.Properties()));
    public static final RegistryObject<Item> TENT_RED_ITEM =
            ITEMS.register("tent_red", () -> new BlockItem(ModBlocks.TENT_RED.get(), new Item.Properties()));

    public static final RegistryObject<Item> BARREL_ITEM =
            ITEMS.register("barrel", () -> new BlockItem(ModBlocks.BARREL.get(), new Item.Properties()));

    public static final RegistryObject<Item> PLANK_LADDER_ITEM =
            ITEMS.register("plank_ladder", () -> new BlockItem(ModBlocks.PLANK_LADDER.get(), new Item.Properties()));

    public static final RegistryObject<Item> POST_ITEM =
            ITEMS.register("post", () -> new BlockItem(ModBlocks.POST.get(), new Item.Properties()));

    public static final RegistryObject<Item> POST_TIP_ITEM =
            ITEMS.register("post_tip", () -> new BlockItem(ModBlocks.POST_TIP.get(), new Item.Properties()));

    public static final RegistryObject<Item> PLANK_SECTION_ITEM =
            ITEMS.register("plank_section",
                    () -> new BlockItem(ModBlocks.PLANK_SECTION.get(), new Item.Properties()));

    public static final RegistryObject<Item> WIRE_SECTION_ITEM =
            ITEMS.register("wire_section",
                    () -> new BlockItem(ModBlocks.WIRE_SECTION.get(), new Item.Properties()));

    public static final RegistryObject<Item> MESH_SECTION_ITEM =
            ITEMS.register("mesh_section",
                    () -> new BlockItem(ModBlocks.MESH_SECTION.get(), new Item.Properties()));

    public static final RegistryObject<Item> SHEET_SECTION_ITEM =
            ITEMS.register("sheet_section",
                    () -> new BlockItem(ModBlocks.SHEET_SECTION.get(), new Item.Properties()));

    public static final RegistryObject<Item> RUSTED_MESH_0_ITEM =
            ITEMS.register("rusted_mesh_0",
                    () -> new BlockItem(ModBlocks.RUSTED_MESH_0.get(), new Item.Properties()));

    public static final RegistryObject<Item> RUSTED_MESH_1_ITEM =
            ITEMS.register("rusted_mesh_1",
                    () -> new BlockItem(ModBlocks.RUSTED_MESH_1.get(), new Item.Properties()));

    public static final RegistryObject<Item> RUSTED_SHEET_0_ITEM =
            ITEMS.register("rusted_sheet_0",
                    () -> new BlockItem(ModBlocks.RUSTED_SHEET_0.get(), new Item.Properties()));

    public static final RegistryObject<Item> RUSTED_SHEET_1_ITEM =
            ITEMS.register("rusted_sheet_1",
                    () -> new BlockItem(ModBlocks.RUSTED_SHEET_1.get(), new Item.Properties()));

    public static final RegistryObject<Item> RUSTED_WIRE_0_ITEM =
            ITEMS.register("rusted_wire_0",
                    () -> new BlockItem(ModBlocks.RUSTED_WIRE_0.get(), new Item.Properties()));

    public static final RegistryObject<Item> RUSTED_WIRE_1_ITEM =
            ITEMS.register("rusted_wire_1",
                    () -> new BlockItem(ModBlocks.RUSTED_WIRE_1.get(), new Item.Properties()));

    /** Отладочная палочка: читает данные NPC в чат, не меняя их. */
    public static final RegistryObject<Item> NPC_DEBUG_WAND =
            ITEMS.register("npc_debug_wand", NpcDebugWandItem::new);

    /** ВРЕМЕННЫЙ: смена роли NPC в обе стороны для проверки инвентаря. */
    public static final RegistryObject<Item> NPC_ROLE_SWAP_DEBUG =
            ITEMS.register("npc_role_swap_debug", NpcRoleSwapDebugItem::new);

    public static final RegistryObject<ForgeSpawnEggItem> BASE_GUARDIAN_SPAWN_EGG =
            ITEMS.register("base_guardian_spawn_egg", () ->
                    new ForgeSpawnEggItem(ModEntities.BASE_GUARDIAN, 0x3A3A3A, 0xF28C28,
                            new Item.Properties()));

    public static final RegistryObject<ForgeSpawnEggItem> BASE_SURVIVOR_SPAWN_EGG =
            ITEMS.register("base_survivor_spawn_egg", () ->
                    new ForgeSpawnEggItem(ModEntities.BASE_SURVIVOR, 0x6B6B6B, 0xD9C08C,
                            new Item.Properties()));

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
    }

    private ModItems() {
    }
}
