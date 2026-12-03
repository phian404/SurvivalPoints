package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.camp.terrain.CampTrees;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Контракт разбора дерева в {@link CampTrees}.
 *
 * <p>Сценарии работают на блоках, поставленных вручную: ствол и крона
 * строятся по известным координатам, поэтому ожидаемый результат можно
 * посчитать в тесте, а не брать из генератора мира.
 */
@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class CampTreesGameTests {

    /**
     * Одинокое дерево разбирается целиком: все брёвна ствола и вся листва,
     * которая к нему ближе, попадают в дерево, а обход считается полным.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100)
    public static void single_tree_is_collected_as_whole(GameTestHelper helper) {
        BlockPos[] trunk = {
                place(helper, 2, 1, 2, Blocks.OAK_LOG),
                place(helper, 2, 2, 2, Blocks.OAK_LOG),
                place(helper, 2, 3, 2, Blocks.OAK_LOG),
                place(helper, 2, 4, 2, Blocks.OAK_LOG)};
        BlockPos trunkBase = trunk[0];
        BlockPos top = trunk[trunk.length - 1];
        BlockPos leaf1 = place(helper, 3, 4, 2, Blocks.OAK_LEAVES);
        BlockPos leaf2 = place(helper, 2, 4, 3, Blocks.OAK_LEAVES);
        BlockPos leaf3 = place(helper, 1, 4, 2, Blocks.OAK_LEAVES);

        CampTrees.TreeBlocks tree = CampTrees.collectTree(helper.getLevel(), trunkBase);

        if (!tree.isComplete()) {
            helper.fail("обход одинокого дерева прервался");
            return;
        }
        if (tree.getTrunk().size() != trunk.length) {
            helper.fail("в стволе " + tree.getTrunk().size() + " брёвен вместо " + trunk.length);
            return;
        }
        if (!tree.getTrunk().contains(top)) {
            helper.fail("верхнее бревно не попало в ствол");
            return;
        }
        for (BlockPos leaf : new BlockPos[]{leaf1, leaf2, leaf3}) {
            if (!tree.getCanopy().contains(leaf) && !tree.getTrunk().contains(leaf)) {
                helper.fail("листва своего дерева не попала в крону: " + leaf);
                return;
            }
        }
        helper.succeed();
    }

    /**
     * Листва соседнего дерева не присваивается: блок ближе к чужому стволу
     * уходит в спорный набор, а равноудалённый тоже не считается своим.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100)
    public static void neighbour_leaves_stay_out_of_canopy(GameTestHelper helper) {
        BlockPos ownTrunk = place(helper, 1, 1, 1, Blocks.OAK_LOG);
        place(helper, 1, 2, 1, Blocks.OAK_LOG);
        place(helper, 1, 3, 1, Blocks.OAK_LOG);
        BlockPos foreignTrunk = place(helper, 5, 1, 1, Blocks.OAK_LOG);
        place(helper, 5, 2, 1, Blocks.OAK_LOG);
        place(helper, 5, 3, 1, Blocks.OAK_LOG);
        BlockPos ownLeaf = place(helper, 2, 3, 1, Blocks.OAK_LEAVES);
        BlockPos tiedLeaf = place(helper, 3, 3, 1, Blocks.OAK_LEAVES);
        BlockPos foreignLeaf = place(helper, 4, 3, 1, Blocks.OAK_LEAVES);

        CampTrees.TreeBlocks tree = CampTrees.collectTree(helper.getLevel(), ownTrunk);

        if (!tree.getTrunk().contains(ownTrunk) || tree.getTrunk().contains(foreignTrunk)) {
            helper.fail("стволы деревьев перепутаны");
            return;
        }
        if (!tree.getCanopy().contains(ownLeaf)) {
            helper.fail("ближняя своя листва не попала в крону");
            return;
        }
        if (tree.getCanopy().contains(foreignLeaf) || tree.getCanopy().contains(tiedLeaf)) {
            helper.fail("в крону попало дерево соседа или спорный блок");
            return;
        }
        if (!tree.getSpare().contains(foreignLeaf) || !tree.getSpare().contains(tiedLeaf)) {
            helper.fail("чужая и спорная листва не попали в спорный набор");
            return;
        }
        helper.succeed();
    }

    private static BlockPos place(GameTestHelper helper, int x, int y, int z,
                                  net.minecraft.world.level.block.Block block) {
        BlockPos pos = helper.absolutePos(new BlockPos(x, y, z));
        helper.getLevel().setBlock(pos, block.defaultBlockState(), 3);
        return pos;
    }
}
