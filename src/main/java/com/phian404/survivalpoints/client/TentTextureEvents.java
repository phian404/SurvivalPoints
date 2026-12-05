package com.phian404.survivalpoints.client;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.TextureStitchEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Adds the vanilla white bed texture to the block atlas so it can be used by
 * the tent's baked block model.
 */
@Mod.EventBusSubscriber(
        modid = com.phian404.survivalpoints.SurvivalPointsMod.MOD_ID,
        bus = Mod.EventBusSubscriber.Bus.MOD,
        value = Dist.CLIENT
)
public final class TentTextureEvents {
    private static final ResourceLocation WHITE_BED_TEXTURE =
            new ResourceLocation("minecraft", "entity/bed/white");

    private TentTextureEvents() {
    }

    @SubscribeEvent
    public static void onTextureStitch(TextureStitchEvent.Pre event) {
        if (InventoryMenu.BLOCK_ATLAS.equals(event.getAtlas().location())) {
            event.addSprite(WHITE_BED_TEXTURE);
        }
    }
}
