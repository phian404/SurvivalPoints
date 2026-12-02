package com.phian404.survivalpoints.client.model;

import com.phian404.survivalpoints.client.SurvivorBodyModel;
import com.phian404.survivalpoints.entity.BaseSurvivorNpcEntity;
import net.minecraft.client.model.geom.ModelPart;

/** Модель базового выжившего: без боевых поз стража. */
public class SurvivorModel extends SurvivorBodyModel<BaseSurvivorNpcEntity> {

    public SurvivorModel(ModelPart root) {
        super(root);
    }
}
