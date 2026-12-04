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
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Горизонтальный брус опоры: торец к вертикальной колонне, накладка к
 * полублоку, коллизия по модели (верхняя половина клетки) и удаление с
 * дропом, когда опор на концах нет.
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
                .setValue(PostBlock.END_NEG, PostBlock.EndType.POST), 3);
        BlockState beam = level.getBlockState(beamPos);
        helper.assertTrue(beam.getValue(PostBlock.AXIS) == Direction.Axis.X, "брус должен лечь по оси X");
        helper.assertTrue(beam.getValue(PostBlock.END_NEG) == PostBlock.EndType.POST,
                "торец к колонне должен быть выступом");

        AABB beamBox = beam.getShape(level, beamPos, null).bounds();
        helper.assertTrue(Math.abs(beamBox.minY - 0.5D) < 1.0E-4D, "брус в верхней половине: " + beamBox);
        helper.assertTrue(Math.abs(beamBox.maxY - 1.0D) < 1.0E-4D, "верх бруса по потолку клетки: " + beamBox);
        helper.assertTrue(beamBox.minX < 0.0D, "выступ уходит в клетку колонны: " + beamBox);

        AABB collision = beam.getCollisionShape(level, beamPos).bounds();
        helper.assertTrue(collision.minY > 0.49D && collision.maxY < 1.01D,
                "коллизия не должна занимать всю высоту клетки: " + collision);

        // Полублок на другом конце: накладка во всю грань клетки, без выступа наружу.
        BlockPos slabPos = beamPos.east();
        helper.setBlock(ground.east().east(), Blocks.STONE);
        AABB beamOnly = beam.getShape(level, beamPos, null).bounds();
        helper.assertTrue(beamOnly.minZ > 0.24D && beamOnly.maxZ < 0.76D,
                "без полублока брус узкий по поперечной оси: " + beamOnly);
        level.setBlock(slabPos, Blocks.STONE_SLAB.defaultBlockState(), 3);
        beam = level.getBlockState(beamPos);
        helper.assertTrue(beam.getValue(PostBlock.END_POS) == PostBlock.EndType.SLAB,
                "полублок на конце должен давать накладку");
        AABB withSlab = beam.getShape(level, beamPos, null).bounds();
        helper.assertTrue(withSlab.minZ < 1.0E-4D && withSlab.maxZ > 0.999D,
                "накладка накрывает всю ширину клетки: " + withSlab);
        helper.assertTrue(withSlab.maxX < 1.0D + 1.0E-4D, "накладка не выходит за клетку: " + withSlab);
        helper.assertTrue(withSlab.minY < 1.0E-4D && withSlab.maxY > 0.999D,
                "накладка идёт во всю высоту клетки, чтобы достать нижний полублок: " + withSlab);

        // Угловой случай: второй брус подходит к тому же полублоку с другой стороны.
        BlockPos cornerPos = slabPos.north();
        level.setBlock(cornerPos, post.setValue(PostBlock.AXIS, Direction.Axis.Z)
                .setValue(PostBlock.END_POS, PostBlock.EndType.SLAB), 3);
        BlockState corner = level.getBlockState(cornerPos);
        helper.assertTrue(corner.getValue(PostBlock.END_POS) == PostBlock.EndType.SLAB,
                "второй брус у того же полублока тоже получает накладку");
        AABB cornerBox = corner.getShape(level, cornerPos, null).bounds();
        helper.assertTrue(cornerBox.minX < 1.0E-4D && cornerBox.maxX > 0.999D,
                "накладка второго бруса накрывает всю ширину клетки: " + cornerBox);

        level.destroyBlock(slabPos, false);
        helper.assertTrue(level.getBlockState(beamPos).getValue(PostBlock.END_POS) == PostBlock.EndType.NONE,
                "без полублока накладка снимается");
        helper.assertTrue(level.getBlockState(cornerPos).isAir(),
                "брус, державшийся только на полублоке, исчезает вместе с ним");

        level.destroyBlock(postPos, false);
        helper.assertTrue(level.getBlockState(beamPos).isAir(),
                "без колонны на торце брус должен исчезнуть: " + level.getBlockState(beamPos));
        helper.succeed();
    }
}
