package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class BarrelLightGameTests {

    /**
     * Свет выходит из горловины: над бочкой появляется невидимый источник,
     * а сама клетка бочки не светится, иначе свет шёл бы сквозь её стенки.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100)
    public static void barrel_lights_from_the_top(GameTestHelper helper) {
        BlockPos pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, ModBlocks.BARREL.get());
        helper.succeedWhen(() -> {
            BlockState above = helper.getBlockState(pos.above());
            if (!above.is(Blocks.LIGHT)) {
                throw new IllegalStateException("над бочкой нет источника света: " + above);
            }
            if (above.getValue(LightBlock.LEVEL) != 13) {
                throw new IllegalStateException("яркость над бочкой " + above.getValue(LightBlock.LEVEL));
            }
            if (helper.getBlockState(pos).getLightEmission(helper.getLevel(), pos) != 0) {
                throw new IllegalStateException("светится сама клетка бочки");
            }
        });
    }

    /** Убрали бочку — ушёл и свет над ней. */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100)
    public static void light_goes_away_with_the_barrel(GameTestHelper helper) {
        BlockPos pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, ModBlocks.BARREL.get());
        helper.runAfterDelay(40, () -> {
            helper.setBlock(pos, Blocks.AIR);
            helper.assertBlockPresent(Blocks.AIR, pos.above());
            helper.succeed();
        });
    }
}
