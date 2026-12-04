package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.camp.block.fence.PostBlock;
import com.phian404.survivalpoints.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Горизонтальный брус опоры: торец к вертикальной колонне, коллизия по модели
 * (верхняя половина клетки) и удаление с дропом, когда опор на концах нет.
 */
@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class PostBeamGameTests {

    @GameTest(template = "empty3x3x3", timeoutTicks = 100, batch = "postBeam")
    public static void beam_attaches_to_post_and_falls_without_it(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = new BlockPos(1, 0, 1);
        helper.setBlock(ground, Blocks.STONE);
        helper.setBlock(ground.east(), Blocks.STONE);
        BlockPos postPos = helper.absolutePos(ground.above());
        BlockPos beamPos = postPos.east();

        BlockState post = ModBlocks.POST.get().defaultBlockState();
        level.setBlock(postPos, post, 3);
        helper.assertTrue(level.getBlockState(postPos).getValue(PostBlock.AXIS) == Direction.Axis.Y,
                "вертикальная опора должна ставиться с осью Y");

        level.setBlock(beamPos, post.setValue(PostBlock.AXIS, Direction.Axis.X)
                .setValue(PostBlock.NEG, true), 3);
        BlockState beam = level.getBlockState(beamPos);
        helper.assertTrue(beam.getValue(PostBlock.AXIS) == Direction.Axis.X, "брус должен лечь по оси X");
        helper.assertTrue(beam.getValue(PostBlock.NEG), "торец к колонне должен быть выступом");

        AABB beamBox = beam.getShape(level, beamPos, null).bounds();
        helper.assertTrue(Math.abs(beamBox.minY - 0.5D) < 1.0E-4D, "брус в верхней половине: " + beamBox);
        helper.assertTrue(Math.abs(beamBox.maxY - 1.0D) < 1.0E-4D, "верх бруса по потолку клетки: " + beamBox);
        helper.assertTrue(beamBox.minX < 0.0D, "выступ уходит в клетку колонны: " + beamBox);

        AABB collision = beam.getCollisionShape(level, beamPos).bounds();
        helper.assertTrue(collision.minY > 0.49D && collision.maxY < 1.01D,
                "коллизия не должна занимать всю высоту клетки: " + collision);

        level.destroyBlock(postPos, false);
        helper.assertTrue(level.getBlockState(beamPos).isAir(),
                "без колонны на торце брус должен исчезнуть: " + level.getBlockState(beamPos));
        helper.succeed();
    }
}
