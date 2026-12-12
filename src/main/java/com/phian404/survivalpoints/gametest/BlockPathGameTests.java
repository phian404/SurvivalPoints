package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.camp.block.TentBlock;
import com.phian404.survivalpoints.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Проходимость декора для поиска пути.
 *
 * <p>Коллизия у бочки и палатки — неполный куб, а ванильное правило считает
 * такой блок проходимым. Маршрут вёл жителя сквозь бочку или ткань, тело
 * упиралось, и он стоял на месте до таймаута отдыха. Эти проверки держат
 * клетки закрытыми для pathfinder.
 */
@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class BlockPathGameTests {

    /** Бочка закрыта для пути: её обходят, а не пытаются пройти сквозь. */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100, batch = "blockPathBarrel")
    public static void barrel_blocks_pathfinding(GameTestHelper helper) {
        BlockPos pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, ModBlocks.BARREL.get());
        BlockState state = helper.getBlockState(pos);
        if (state.isPathfindable(helper.getLevel(), helper.absolutePos(pos),
                PathComputationType.LAND)) {
            throw new IllegalStateException("pathfinder считает бочку проходимой");
        }
        helper.succeed();
    }

    /**
     * Якорь палатки закрыт для пути.
     *
     * <p>Коллизия полотна выходит за клетку, но pathfinder смотрит только на
     * состояние блока: неполный куб он считает проходимым и ведёт маршрут
     * сквозь ткань. Тело дальше останавливает коллизия, и житель трётся о
     * палатку вместо того, чтобы обойти её.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100, batch = "blockPathTent")
    public static void tent_blocks_pathfinding(GameTestHelper helper) {
        BlockPos pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, ModBlocks.TENT_BLACK.get().defaultBlockState()
                .setValue(TentBlock.FACING, Direction.NORTH));
        BlockState state = helper.getBlockState(pos);
        if (!(state.getBlock() instanceof TentBlock)) {
            throw new IllegalStateException("палатка не встала: " + state);
        }
        if (state.isPathfindable(helper.getLevel(), helper.absolutePos(pos),
                PathComputationType.LAND)) {
            throw new IllegalStateException("pathfinder считает палатку проходимой");
        }
        helper.succeed();
    }
}
