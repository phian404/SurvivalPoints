package com.phian404.survivalpoints.client;

import com.phian404.survivalpoints.client.gun.NativeGunAimPose;
import com.phian404.survivalpoints.client.gun.NpcReloadClientEvents;
import com.phian404.survivalpoints.client.render.GuardianRenderer;
import com.phian404.survivalpoints.client.render.SurvivorNpcRenderer;
import com.phian404.survivalpoints.client.render.TentBlockEntityRenderer;
import com.phian404.survivalpoints.init.ModBlocks;
import com.phian404.survivalpoints.init.ModBlockEntities;
import com.phian404.survivalpoints.init.ModEntities;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * Клиентская регистрация: рендереры сущностей, слои блоков, подгрузка моделей.
 *
 * <p>Сами рендереры — {@code client/render}, модели — {@code client/model}.
 * Здесь остаются только подписки на события.
 */
@Mod.EventBusSubscriber(modid = "survivalpoints", bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ModEntityRenderers {

    /**
     * Render type cutout для блоков с прозрачными текстурами (ворота, секции
     * ограждений). Без этого прозрачные пиксели рендерятся чёрными.
     */
    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        // TACZ необязателен: клиентские обработчики его событий регистрируем только при наличии мода.
        if (ModList.get().isLoaded("tacz")) {
            event.enqueueWork(NpcReloadClientEvents::register);
        }

        cutout(ModBlocks.CAMP_GATE.get());
        cutout(ModBlocks.MESH_GATE.get());
        cutout(ModBlocks.CAMP_GATE_LEAF.get());
        cutout(ModBlocks.CAMP_GATE_RAIL.get());
        cutout(ModBlocks.CAMP_GATE_RAIL_SIGN.get());

        // Бочка: в текстуре есть прозрачная область, поэтому cutout, иначе
        // на границах UV-областей прозрачные пиксели дают тёмные края.
        cutout(ModBlocks.BARREL.get());

        // Модульные ограждения (спека v1.1.7-final, D-14):
        // wire, mesh и sheet — cutout: в их текстурах есть прозрачные пиксели.
        // При solid-рендере альфа игнорируется и прозрачные пиксели становятся чёрными.
        cutout(ModBlocks.WIRE_SECTION.get());
        cutout(ModBlocks.MESH_SECTION.get());
        cutout(ModBlocks.SHEET_SECTION.get());

        // Ржавые вариации материалов — те же geometry/альфа-требования, cutout.
        cutout(ModBlocks.RUSTED_MESH_0.get());
        cutout(ModBlocks.RUSTED_MESH_1.get());
        cutout(ModBlocks.RUSTED_SHEET_0.get());
        cutout(ModBlocks.RUSTED_SHEET_1.get());
        cutout(ModBlocks.RUSTED_WIRE_0.get());
        cutout(ModBlocks.RUSTED_WIRE_1.get());
    }

    private static void cutout(net.minecraft.world.level.block.Block block) {
        ItemBlockRenderTypes.setRenderLayer(block, RenderType.cutout());
    }

    @SubscribeEvent
    public static void registerEntityRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.BASE_GUARDIAN.get(), GuardianRenderer::new);
        event.registerEntityRenderer(ModEntities.BASE_SURVIVOR.get(), SurvivorNpcRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.TENT_BE.get(), TentBlockEntityRenderer::new);
    }

    /**
     * Регистрирует ванильные pulling-модели арбалета как дополнительные модели.
     * Без этого ModelManager.getModel() для них возвращает missing-model
     * (куб с ошибочной текстурой), хотя сами модели существуют в ваниле.
     */
    @SubscribeEvent
    public static void registerAdditionalModels(ModelEvent.RegisterAdditional event) {
        event.register(ModelResourceLocation.vanilla("crossbow_pulling_0", "inventory"));
        event.register(ModelResourceLocation.vanilla("crossbow_pulling_1", "inventory"));
        event.register(ModelResourceLocation.vanilla("crossbow_pulling_2", "inventory"));
    }

    /**
     * TaCZ gun packs expose their third-person arm poses as resource JSON.
     * The native reader is loaded only when TaCZ is present.
     */
    @SubscribeEvent
    public static void registerReloadListeners(RegisterClientReloadListenersEvent event) {
        if (ModList.get().isLoaded("tacz")) {
            event.registerReloadListener(NativeGunAimPose.get());
        }
    }

    private ModEntityRenderers() {
    }
}
