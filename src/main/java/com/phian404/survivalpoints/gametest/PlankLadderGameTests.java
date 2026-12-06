package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class PlankLadderGameTests {

    /** Лестница висит без стены и переживает удаление блока за спиной. */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100)
    public static void ladder_hangs_without_wall(GameTestHelper helper) {
        BlockPos pos = new BlockPos(1, 1, 1);
        BlockPos behind = pos.south();
        helper.setBlock(behind, Blocks.STONE);
        helper.setBlock(pos, ladder());
        helper.runAfterDelay(20, () -> {
            helper.setBlock(behind, Blocks.AIR);
            helper.assertBlockPresent(ModBlocks.PLANK_LADDER.get(), pos);
            helper.succeed();
        });
    }

    /** Столбец вниз: нижняя лестница держится без опоры и остаётся в climbable. */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100)
    public static void ladder_column_hangs_downwards(GameTestHelper helper) {
        BlockPos top = new BlockPos(1, 1, 1);
        helper.setBlock(top.above(), Blocks.STONE);
        helper.setBlock(top, ladder());
        helper.setBlock(top.below(), ladder());
        helper.runAfterDelay(20, () -> {
            helper.assertBlockPresent(ModBlocks.PLANK_LADDER.get(), top);
            helper.assertBlockPresent(ModBlocks.PLANK_LADDER.get(), top.below());
            if (!helper.getBlockState(top.below()).is(BlockTags.CLIMBABLE)) {
                throw new IllegalStateException("нижняя лестница вне тега climbable");
            }
            helper.succeed();
        });
    }

    private static BlockState ladder() {
        return ModBlocks.PLANK_LADDER.get().defaultBlockState()
                .setValue(LadderBlock.FACING, Direction.NORTH);
    }
}
