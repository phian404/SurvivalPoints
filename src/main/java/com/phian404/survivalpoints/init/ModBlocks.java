package com.phian404.survivalpoints.init;

import com.phian404.survivalpoints.SurvivalPointsMod;
import com.phian404.survivalpoints.camp.block.BarrelBlock;
import com.phian404.survivalpoints.camp.block.CampGateBlock;
import com.phian404.survivalpoints.camp.block.CampGateLeafBlock;
import com.phian404.survivalpoints.camp.block.CampGatePathBlock;
import com.phian404.survivalpoints.camp.block.CampGatePostTipBlock;
import com.phian404.survivalpoints.camp.block.CampGateRailBlock;
import com.phian404.survivalpoints.camp.block.CampGateRailSignBlock;
import com.phian404.survivalpoints.camp.block.CampRadioBlock;
import com.phian404.survivalpoints.camp.block.MeshGateBlock;
import com.phian404.survivalpoints.camp.block.PlankLadderBlock;
import com.phian404.survivalpoints.camp.block.TentBlock;
import com.phian404.survivalpoints.camp.block.fence.MeshSectionBlock;
import com.phian404.survivalpoints.camp.block.fence.PlankSectionBlock;
import com.phian404.survivalpoints.camp.block.fence.PostBlock;
import com.phian404.survivalpoints.camp.block.fence.PostTipBlock;
import com.phian404.survivalpoints.camp.block.fence.SheetSectionBlock;
import com.phian404.survivalpoints.camp.block.fence.WireSectionBlock;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * Регистрация блоков.
 *
 * <p>Только блоки: предметы — {@link ModItems}, блок-сущности —
 * {@link ModBlockEntities}. Раньше все три реестра жили здесь и тянули друг
 * друга, из-за чего {@code ModEntities} обращался к {@code ModBlocks.ITEMS}.
 */
public final class ModBlocks {

    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, SurvivalPointsMod.MOD_ID);

    public static final RegistryObject<Block> CAMP_RADIO =
            BLOCKS.register("camp_radio", CampRadioBlock::new);

    public static final RegistryObject<Block> CAMP_GATE =
            BLOCKS.register("camp_gate", CampGateBlock::new);

    /** Калитка из сетки: та же дверь 1×2, полотно — рабица лагеря. */
    public static final RegistryObject<Block> MESH_GATE =
            BLOCKS.register("mesh_gate", MeshGateBlock::new);

    /** Клетка откатной створки ворот лагеря 3×3 (девять клеток на створку). */
    public static final RegistryObject<Block> CAMP_GATE_LEAF =
            BLOCKS.register("camp_gate_leaf", CampGateLeafBlock::new);

    /** Балка-рельс откатных ворот над проёмом и вдоль стены. */
    public static final RegistryObject<Block> CAMP_GATE_RAIL =
            BLOCKS.register("camp_gate_rail", CampGateRailBlock::new);

    /** Центральная клетка балки с табличкой лагеря и состоянием ворот. */
    public static final RegistryObject<Block> CAMP_GATE_RAIL_SIGN =
            BLOCKS.register("camp_gate_rail_sign", CampGateRailSignBlock::new);

    /** Наконечник стойки ворот с фонарём на внешней грани. */
    public static final RegistryObject<Block> CAMP_GATE_POST_TIP =
            BLOCKS.register("camp_gate_post_tip", CampGatePostTipBlock::new);

    /**
     * Порог калитки: тропинка, которая не превращается в землю под дверью.
     * Ванильный {@code dirt_path} деградирует под {@code DoorBlock}; этот блок
     * разрешает опору для калитки и сохраняет полотно дорожки в проёме.
     */
    public static final RegistryObject<Block> CAMP_GATE_PATH =
            BLOCKS.register("camp_gate_path", CampGatePathBlock::new);

    /** Три цветовых варианта одной палатки Blockbench. */
    public static final RegistryObject<Block> TENT_BLACK = BLOCKS.register("tent_black", TentBlock::new);
    public static final RegistryObject<Block> TENT_GREEN = BLOCKS.register("tent_green", TentBlock::new);
    public static final RegistryObject<Block> TENT_RED = BLOCKS.register("tent_red", TentBlock::new);

    /** Деревянная бочка: декоративная модель Blockbench, не полный куб. */
    public static final RegistryObject<Block> BARREL = BLOCKS.register("barrel", BarrelBlock::new);

    /**
     * Дощатая лестница: своя логика ({@link PlankLadderBlock}) — опора не нужна,
     * ставится на верхнюю и нижнюю грань и тянется вниз. Модель Blockbench на
     * текстуре {@code minecraft:block/stripped_oak_log}. В теге
     * {@code minecraft:climbable} — без него по блоку нельзя взбираться.
     */
    public static final RegistryObject<Block> PLANK_LADDER =
            BLOCKS.register("plank_ladder", PlankLadderBlock::new);

    // === Модульные ограждения по спеке v1.1.7-final ===
    // Единственная система ограждений. Legacy camp_fence / camp_fence_post /
    // camp_barbed_wire / camp_barbed_wire_bracket / camp_wire_web удалены при
    // очистке старых попыток.

    /** Опора периметра: обтёсанное бревно 8×8 px, стекуется вертикально. */
    public static final RegistryObject<Block> POST = BLOCKS.register("post", PostBlock::new);

    /** Наконечник опоры: оголовок 8×8×10 px на верхушку столба. */
    public static final RegistryObject<Block> POST_TIP =
            BLOCKS.register("post_tip", PostTipBlock::new);

    /** Секция из досок: две доски с просветом, коллизия — забор 1.5 блока. */
    public static final RegistryObject<Block> PLANK_SECTION =
            BLOCKS.register("plank_section", PlankSectionBlock::new);

    /** Секция колючей проволоки: две нити на высотах 4..6 и 12..14. */
    public static final RegistryObject<Block> WIRE_SECTION =
            BLOCKS.register("wire_section", WireSectionBlock::new);

    /** Секция сетки «рабица»: плоская панель 2 px со сшиванием при стековании. */
    public static final RegistryObject<Block> MESH_SECTION =
            BLOCKS.register("mesh_section", MeshSectionBlock::new);

    /** Секция листа: панель с рейками на торцах и сшиванием при стековании. */
    public static final RegistryObject<Block> SHEET_SECTION =
            BLOCKS.register("sheet_section", SheetSectionBlock::new);

    // === Ржавые вариации материалов (решение заказчика) ===
    // Отдельные block-id с той же геометрией и той же логикой; отличаются только
    // текстурой. Сшиваются с базовым вариантом своего материала: см.
    // StackedSectionBlock.isSameMaterial() и isinstance-проверки в подклассах.

    /** Сетка, слабый налёт ржавчины (индекс 0). */
    public static final RegistryObject<Block> RUSTED_MESH_0 =
            BLOCKS.register("rusted_mesh_0", MeshSectionBlock::new);

    /** Сетка, сильный налёт ржавчины (индекс 1). */
    public static final RegistryObject<Block> RUSTED_MESH_1 =
            BLOCKS.register("rusted_mesh_1", MeshSectionBlock::new);

    /** Лист, слабый налёт ржавчины (индекс 0). */
    public static final RegistryObject<Block> RUSTED_SHEET_0 =
            BLOCKS.register("rusted_sheet_0", SheetSectionBlock::new);

    /** Лист, сильный налёт ржавчины (индекс 1). */
    public static final RegistryObject<Block> RUSTED_SHEET_1 =
            BLOCKS.register("rusted_sheet_1", SheetSectionBlock::new);

    /** Проволока, слабый налёт ржавчины (индекс 0). */
    public static final RegistryObject<Block> RUSTED_WIRE_0 =
            BLOCKS.register("rusted_wire_0", WireSectionBlock::new);

    /** Проволока, сильный налёт ржавчины (индекс 1). */
    public static final RegistryObject<Block> RUSTED_WIRE_1 =
            BLOCKS.register("rusted_wire_1", WireSectionBlock::new);

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
    }

    private ModBlocks() {
    }
}
