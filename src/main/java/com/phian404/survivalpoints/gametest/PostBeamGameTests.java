package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.camp.block.fence.PostBlock;
import com.phian404.survivalpoints.camp.block.fence.SectionBlock;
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
        helper.assertTrue(beamBox.minZ > 0.24D && beamBox.maxZ < 0.76D,
                "у одиночного бруса у столба выступ 8 px, без квадратов 4×4 по бокам: " + beamBox);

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
    public static void two_perpendicular_beams_need_a_slab_for_the_corner(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = new BlockPos(1, 0, 1);
        helper.setBlock(ground, Blocks.STONE);
        BlockPos postPos = helper.absolutePos(ground.above());
        BlockState post = ModBlocks.POST.get().defaultBlockState();
        level.setBlock(postPos, post, 3);

        BlockPos east = postPos.east();
        BlockPos north = postPos.north();
        level.setBlock(east, post.setValue(PostBlock.AXIS, Direction.Axis.X)
                .setValue(PostBlock.END_NEG, PostBlock.EndType.POST), 3);
        level.setBlock(north, post.setValue(PostBlock.AXIS, Direction.Axis.Z)
                .setValue(PostBlock.END_POS, PostBlock.EndType.POST), 3);

        BlockState eastBeam = level.getBlockState(east);
        helper.assertTrue(eastBeam.getValue(PostBlock.END_NEG) == PostBlock.EndType.POST,
                "без полублока перпендикулярный брус оставляет только торец: " + eastBeam);
        AABB eastBox = eastBeam.getShape(level, east, null).bounds();
        helper.assertTrue(eastBox.minZ > 0.24D && eastBox.maxZ < 0.76D,
                "квадрата 4×4 в пустоту нет, у торца язык 8 px: " + eastBox);
        BlockState northBeam = level.getBlockState(north);
        helper.assertTrue(northBeam.getValue(PostBlock.END_POS) == PostBlock.EndType.POST,
                "брус вдоль Z углов не рисует — угол принадлежит брусу вдоль X: " + northBeam);

        BlockPos south = postPos.south();
        level.setBlock(south, post.setValue(PostBlock.AXIS, Direction.Axis.Z)
                .setValue(PostBlock.END_NEG, PostBlock.EndType.POST), 3);

        BlockPos northSlab = east.north();
        level.setBlock(northSlab, Blocks.STONE_SLAB.defaultBlockState(), 3);
        eastBeam = level.getBlockState(east);
        helper.assertTrue(eastBeam.getValue(PostBlock.END_NEG) == PostBlock.EndType.POST_NEG,
                "полублок между брусами достраивает угол: " + eastBeam);
        eastBox = eastBeam.getShape(level, east, null).bounds();
        helper.assertTrue(eastBox.minZ < 1.0E-4D, "угол доходит до северной грани: " + eastBox);
        helper.assertTrue(eastBox.maxZ < 13.0D / 16.0D, "угол есть только со стороны полублока: " + eastBox);

        BlockPos southSlab = east.south();
        level.setBlock(southSlab, Blocks.STONE_SLAB.defaultBlockState(), 3);
        BlockState both = level.getBlockState(east);
        helper.assertTrue(both.getValue(PostBlock.END_NEG) == PostBlock.EndType.POST_BOTH,
                "полублоки с обеих сторон дают двойной угол: " + both);
        AABB bothBox = both.getShape(level, east, null).bounds();
        helper.assertTrue(bothBox.minZ < 1.0E-4D && bothBox.maxZ > 0.999D,
                "двойной угол накрывает всю ширину клетки: " + bothBox);

        level.setBlock(northSlab, Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(southSlab, Blocks.AIR.defaultBlockState(), 3);
        BlockState lonely = level.getBlockState(east);
        helper.assertTrue(lonely.getValue(PostBlock.END_NEG) == PostBlock.EndType.POST,
                "без полублоков угол снимается, остаётся торец: " + lonely);
        helper.succeed();
    }

    @GameTest(template = "empty3x3x3", timeoutTicks = 100, batch = "postBeam")
    public static void slab_between_beams_builds_the_corner(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = new BlockPos(1, 0, 1);
        helper.setBlock(ground, Blocks.STONE);
        BlockPos postPos = helper.absolutePos(ground.above());
        BlockState post = ModBlocks.POST.get().defaultBlockState();
        level.setBlock(postPos, post, 3);

        BlockPos east = postPos.east();
        BlockPos north = postPos.north();
        level.setBlock(east, post.setValue(PostBlock.AXIS, Direction.Axis.X)
                .setValue(PostBlock.END_NEG, PostBlock.EndType.POST), 3);
        level.setBlock(north, post.setValue(PostBlock.AXIS, Direction.Axis.Z)
                .setValue(PostBlock.END_POS, PostBlock.EndType.POST), 3);
        helper.assertTrue(level.getBlockState(east).getValue(PostBlock.END_NEG) == PostBlock.EndType.POST,
                "без полублока брус остаётся с одним торцом");

        BlockPos slabPos = east.north();
        level.setBlock(slabPos, Blocks.STONE_SLAB.defaultBlockState(), 3);
        BlockState built = level.getBlockState(east);
        helper.assertTrue(built.getValue(PostBlock.END_NEG) == PostBlock.EndType.POST_NEG,
                "полублок между брусами достраивает угол: " + built);
        AABB corner = new AABB(-0.25D, 0.5D, 0.0D, 0.0D, 1.0D, 0.25D);
        helper.assertTrue(built.getShape(level, east, null).toAabbs().stream()
                        .anyMatch(box -> box.intersects(corner)),
                "квадрат 4×4 продолжает полосу полублока: " + built.getShape(level, east, null).bounds());

        level.setBlock(slabPos, Blocks.AIR.defaultBlockState(), 3);
        BlockState restored = level.getBlockState(east);
        helper.assertTrue(restored.getValue(PostBlock.END_NEG) == PostBlock.EndType.POST,
                "полублок убрали — угол снят, остался торец");
        helper.assertTrue(restored.getShape(level, east, null).toAabbs().stream()
                        .noneMatch(box -> box.intersects(corner)),
                "без полублока квадрата 4×4 в углу нет");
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

    @GameTest(template = "empty3x3x3", timeoutTicks = 100, batch = "postBeam")
    public static void section_grows_up_to_the_beam_above(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = new BlockPos(1, 0, 1);
        helper.setBlock(ground, Blocks.STONE);
        BlockPos sectionPos = helper.absolutePos(ground.above());
        helper.setBlock(ground.east(), Blocks.STONE);
        level.setBlock(sectionPos.east(), ModBlocks.POST.get().defaultBlockState()
                .setValue(PostBlock.AXIS, Direction.Axis.Y), 3);
        level.setBlock(sectionPos, ModBlocks.PLANK_SECTION.get().defaultBlockState()
                .setValue(SectionBlock.AXIS, Direction.Axis.X), 3);
        AABB loose = level.getBlockState(sectionPos).getShape(level, sectionPos, null).bounds();
        helper.assertTrue(loose.maxY <= 1.0D + 1.0E-4D,
                "без бруса сверху секция кончается потолком клетки: " + loose);

        level.setBlock(sectionPos.above(), ModBlocks.POST.get().defaultBlockState()
                .setValue(PostBlock.AXIS, Direction.Axis.X), 3);
        BlockState grown = level.getBlockState(sectionPos);
        helper.assertTrue(grown.getValue(SectionBlock.ABOVE_BEAM),
                "секция должна увидеть брус сверху: " + grown);
        AABB joined = grown.getShape(level, sectionPos, null).bounds();
        helper.assertTrue(joined.maxY > 1.4D,
                "торец должен дорасти на 8 px до бруса: " + joined);

        level.setBlock(sectionPos.above(), Blocks.AIR.defaultBlockState(), 3);
        helper.assertFalse(level.getBlockState(sectionPos).getValue(SectionBlock.ABOVE_BEAM),
                "брус убрали — доращивание снимается");
        helper.succeed();
    }
}
