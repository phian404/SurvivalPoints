package com.phian404.survivalpoints.camp.block;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/**
 * Ворота лагеря (временная версия для полигона).
 *
 * <p>Дверь 1×2 на ванильном {@link DoorBlock}: ручное открытие игроком
 * ({@code canOpenByHand=true}) и металлические звуки. Авто-закрытие ночью делает
 * {@code CampManager.tickCamps} через {@code DoorBlock.setOpen(null, ...)}.
 *
 * <p><b>Будущее:</b> выдвижные горизонтальные ворота 3×3 (мультиблок) заменят
 * эту версию — решение владельца, отдельная задача вне волны 2.
 */
public class CampGateBlock extends DoorBlock {

    /** Металлическая дверь, которую можно открыть рукой. */
    public static final BlockSetType CAMP_GATE_TYPE = new BlockSetType(
            "survivalpoints_camp_gate",
            true,
            SoundType.METAL,
            SoundEvents.IRON_DOOR_CLOSE,
            SoundEvents.IRON_DOOR_OPEN,
            SoundEvents.IRON_TRAPDOOR_CLOSE,
            SoundEvents.IRON_TRAPDOOR_OPEN,
            SoundEvents.METAL_PRESSURE_PLATE_CLICK_OFF,
            SoundEvents.METAL_PRESSURE_PLATE_CLICK_ON,
            SoundEvents.STONE_BUTTON_CLICK_OFF,
            SoundEvents.STONE_BUTTON_CLICK_ON
    );

    public CampGateBlock() {
        super(BlockBehaviour.Properties.of()
                .strength(4.0F, 8.0F)
                .requiresCorrectToolForDrops()
                .sound(SoundType.METAL)
                .noOcclusion(), CAMP_GATE_TYPE);
    }

    /**
     * Калитка стоит и на тропинке.
     *
     * <p>{@code dirt_path} на 15/16 блока, поэтому ванильная дверь на нём не
     * держится и слетает при первом обновлении соседей. Под створкой во дворе
     * лежит именно тропинка — дорожка не должна обрываться каменным порогом, —
     * так что опору под нижней половиной разрешаем явно.
     */
    @Override
    public boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        if (state.getValue(HALF) == DoubleBlockHalf.LOWER
                && level.getBlockState(pos.below()).is(Blocks.DIRT_PATH)) {
            return true;
        }
        return super.canSurvive(state, level, pos);
    }
}
