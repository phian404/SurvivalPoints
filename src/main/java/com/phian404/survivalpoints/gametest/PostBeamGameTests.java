package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.camp.block.fence.PostBlock;
import com.phian404.survivalpoints.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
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
        helper.assertTrue(beamBox.minZ < 1.0E-4D && beamBox.maxZ > 0.999D,
                "выступ у колонны во всю ширину, иначе в углу дыра 4×4: " + beamBox);

        AABB collision = beam.getCollisionShape(level, beamPos).bounds();
        helper.assertTrue(collision.minY > 0.49D && collision.maxY < 1.01D,
                "коллизия не должна занимать всю высоту клетки: " + collision);

        // Полублок на конце: его силуэт продолжается в клетку бруса.
        BlockPos slabPos = beamPos.east();
        helper.setBlock(ground.east().east(), Blocks.STONE);
        AABB beamOnly = beam.getShape(level, beamPos, null).bounds();
        helper.assertTrue(beam.getShape(level, beamPos, null).toAabbs().stream()
                        .anyMatch(box -> box.minX < 1.0E-4D && box.maxX > 0.999D
                                && box.minZ > 0.24D && box.maxZ < 0.76D),
                "тело бруса без полублока узкое по поперечной оси: " + beamOnly);

        level.setBlock(slabPos, Blocks.STONE_SLAB.defaultBlockState(), 3);
        beam = level.getBlockState(beamPos);
        helper.assertTrue(beam.getValue(PostBlock.END_POS) == PostBlock.EndType.SLAB_BOTTOM,
                "нижний полублок на конце даёт продолжение в нижней половине");
        AABB lowSlab = beam.getShape(level, beamPos, null).bounds();
        helper.assertTrue(lowSlab.minZ < 1.0E-4D && lowSlab.maxZ > 0.999D,
                "продолжение накрывает всю ширину клетки: " + lowSlab);
        helper.assertTrue(lowSlab.minY < 1.0E-4D, "продолжение идёт от пола: " + lowSlab);
        helper.assertTrue(lowSlab.maxX < 1.0D + 1.0E-4D, "продолжение не выходит за клетку: " + lowSlab);

        level.setBlock(slabPos, Blocks.STONE_SLAB.defaultBlockState()
                .setValue(SlabBlock.TYPE, SlabType.TOP), 3);
        beam = level.getBlockState(beamPos);
        helper.assertTrue(beam.getValue(PostBlock.END_POS) == PostBlock.EndType.SLAB_TOP,
                "верхний полублок даёт продолжение в верхней половине");
        AABB topSlab = beam.getShape(level, beamPos, null).bounds();
        helper.assertTrue(topSlab.minY > 0.49D && topSlab.maxY < 1.01D,
                "продолжение верхнего полублока не спускается вниз: " + topSlab);

        level.setBlock(slabPos, Blocks.STONE_SLAB.defaultBlockState()
                .setValue(SlabBlock.TYPE, SlabType.DOUBLE), 3);
        beam = level.getBlockState(beamPos);
        helper.assertTrue(beam.getValue(PostBlock.END_POS) == PostBlock.EndType.SLAB_DOUBLE,
                "двойной полублок даёт продолжение во всю высоту");

        level.setBlock(slabPos, Blocks.STONE_SLAB.defaultBlockState(), 3);
        beam = level.getBlockState(beamPos);

        // Окружение: второй брус подходит к тому же полублоку с другой стороны.
        BlockPos cornerPos = slabPos.north();
        level.setBlock(cornerPos, post.setValue(PostBlock.AXIS, Direction.Axis.Z)
                .setValue(PostBlock.END_POS, PostBlock.EndType.SLAB_BOTTOM), 3);
        BlockState corner = level.getBlockState(cornerPos);
        helper.assertTrue(corner.getValue(PostBlock.END_POS) == PostBlock.EndType.SLAB_BOTTOM,
                "второй брус у того же полублока тоже получает продолжение");
        AABB cornerBox = corner.getShape(level, cornerPos, null).bounds();
        helper.assertTrue(cornerBox.minX < 1.0E-4D && cornerBox.maxX > 0.999D,
                "продолжение второго бруса накрывает всю ширину клетки: " + cornerBox);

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

    @GameTest(template = "empty3x3x3", timeoutTicks = 100, batch = "postBeam")
    public static void beam_reaches_slab_standing_at_its_side(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = new BlockPos(1, 0, 1);
        helper.setBlock(ground, Blocks.STONE);
        helper.setBlock(ground.east(), Blocks.STONE);
        helper.setBlock(ground.east().north(), Blocks.STONE);
        BlockPos postPos = helper.absolutePos(ground.above());
        BlockPos beamPos = postPos.east();

        BlockState post = ModBlocks.POST.get().defaultBlockState();
        level.setBlock(postPos, post, 3);
        level.setBlock(beamPos, post.setValue(PostBlock.AXIS, Direction.Axis.X)
                .setValue(PostBlock.END_NEG, PostBlock.EndType.POST), 3);
        helper.assertTrue(level.getBlockState(beamPos).getValue(PostBlock.SIDE_NEG) == PostBlock.SideType.NONE,
                "без полублока сбоку накладки нет");

        BlockPos slabPos = beamPos.north();
        level.setBlock(slabPos, Blocks.STONE_SLAB.defaultBlockState(), 3);
        BlockState beam = level.getBlockState(beamPos);
        helper.assertTrue(beam.getValue(PostBlock.SIDE_NEG) == PostBlock.SideType.SLAB_BOTTOM,
                "полублок сбоку бруса даёт накладку: " + beam);
        AABB box = beam.getShape(level, beamPos, null).bounds();
        helper.assertTrue(box.minZ < 1.0E-4D, "накладка доходит до грани клетки: " + box);
        helper.assertTrue(box.minY < 1.0E-4D, "накладка идёт по уровню нижнего полублока: " + box);

        level.setBlock(slabPos, Blocks.STONE_SLAB.defaultBlockState()
                .setValue(SlabBlock.TYPE, SlabType.TOP), 3);
        helper.assertTrue(level.getBlockState(beamPos).getValue(PostBlock.SIDE_NEG) == PostBlock.SideType.SLAB_TOP,
                "верхний полублок сбоку переключает уровень накладки");

        level.setBlock(slabPos, Blocks.AIR.defaultBlockState(), 3);
        helper.assertTrue(level.getBlockState(beamPos).getValue(PostBlock.SIDE_NEG) == PostBlock.SideType.NONE,
                "полублок убрали — накладка снялась");
        helper.succeed();
    }
}
