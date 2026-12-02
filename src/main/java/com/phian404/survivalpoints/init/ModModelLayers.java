package com.phian404.survivalpoints.init;

import com.phian404.survivalpoints.SurvivalPointsMod;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.resources.ResourceLocation;

/** Слои геометрии моделей — рядом с остальной регистрацией клиента. */
public final class ModModelLayers {

    /**
     * Геометрия выжившего с клиновидным выступом торса.
     *
     * <p>Отдельные слои для WIDE и SLIM: выступ добавляется к той же геометрии,
     * что и ванильный игрок, поэтому разница в руках (4px / 3px) сохраняется.
     */
    public static final ModelLayerLocation SURVIVOR_BODY = new ModelLayerLocation(
            ResourceLocation.fromNamespaceAndPath(SurvivalPointsMod.MOD_ID, "survivor_body"),
            "main"
    );

    public static final ModelLayerLocation SURVIVOR_BODY_SLIM = new ModelLayerLocation(
            ResourceLocation.fromNamespaceAndPath(SurvivalPointsMod.MOD_ID, "survivor_body_slim"),
            "main"
    );

    private ModModelLayers() {
    }
}
