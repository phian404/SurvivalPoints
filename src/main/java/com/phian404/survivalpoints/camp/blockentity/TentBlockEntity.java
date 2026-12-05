package com.phian404.survivalpoints.camp.blockentity;

import com.phian404.survivalpoints.init.ModBlockEntities;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * Render anchor for the bed fabric embedded in the tent model.
 * The main tent geometry remains a regular baked block model.
 */
public final class TentBlockEntity extends BlockEntity {
    public TentBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.TENT_BE.get(), pos, state);
    }

    @Override
    public AABB getRenderBoundingBox() {
        return new AABB(
                worldPosition.getX() - 1.0D,
                worldPosition.getY(),
                worldPosition.getZ() - 1.0D,
                worldPosition.getX() + 2.0D,
                worldPosition.getY() + 2.0D,
                worldPosition.getZ() + 2.0D
        );
    }
}
