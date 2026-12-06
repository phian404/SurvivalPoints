package com.phian404.survivalpoints.camp.blockentity;

import com.phian404.survivalpoints.init.ModBlockEntities;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Render anchor for the bed fabric embedded in the tent model.
 * The main tent geometry remains a regular baked block model.
 */
public final class TentBlockEntity extends BlockEntity {
    private static final String RESIDENT_TAG = "Resident";

    /** Житель, за которым закреплена палатка; пусто — палатка свободна. */
    @Nullable
    private UUID resident;

    public TentBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.TENT_BE.get(), pos, state);
    }

    @Nullable
    public UUID getResident() {
        return this.resident;
    }

    public void setResident(@Nullable UUID resident) {
        this.resident = resident;
        this.setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (this.resident != null) {
            tag.putUUID(RESIDENT_TAG, this.resident);
        }
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        this.resident = tag.hasUUID(RESIDENT_TAG) ? tag.getUUID(RESIDENT_TAG) : null;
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
