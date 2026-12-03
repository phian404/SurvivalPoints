package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.camp.terrain.CampTerrainRules;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Контракт правил рельефа лагеря.
 *
 * <p>Проверяются решения, которые генератор принимает по одному блоку:
 * что можно срезать как природный рельеф, что можно подсыпать и как
 * считается высота перехода. Мир и постройка лагеря здесь не нужны.
 */
@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class CampTerrainRulesGameTests {

    @GameTest(template = "empty3x3x3", timeoutTicks = 40)
    public void natural_terrain_excludes_built_blocks(GameTestHelper helper) {
        for (BlockState natural : new BlockState[]{
                Blocks.DIRT.defaultBlockState(),
                Blocks.GRASS_BLOCK.defaultBlockState(),
                Blocks.SAND.defaultBlockState(),
                Blocks.GRAVEL.defaultBlockState(),
                Blocks.CLAY.defaultBlockState(),
                Blocks.STONE.defaultBlockState()}) {
            if (!CampTerrainRules.isNaturalTerrain(natural)) {
                throw new IllegalStateException("рельеф не признан природным: " + natural);
            }
        }
        for (BlockState built : new BlockState[]{
                Blocks.COBBLESTONE.defaultBlockState(),
                Blocks.OAK_PLANKS.defaultBlockState(),
                Blocks.BRICKS.defaultBlockState(),
                Blocks.WATER.defaultBlockState(),
                Blocks.AIR.defaultBlockState()}) {
            if (CampTerrainRules.isNaturalTerrain(built)) {
                throw new IllegalStateException("постройка/жидкость срезана как рельеф: " + built);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty3x3x3", timeoutTicks = 40)
    public void replaceable_soft_excludes_solid_and_fluid(GameTestHelper helper) {
        if (!CampTerrainRules.isReplaceableSoft(Blocks.AIR.defaultBlockState())) {
            throw new IllegalStateException("воздух должен подсыпаться");
        }
        if (!CampTerrainRules.isReplaceableSoft(Blocks.GRASS.defaultBlockState())) {
            throw new IllegalStateException("трава не блокирует движение и должна подсыпаться");
        }
        for (BlockState blocked : new BlockState[]{
                Blocks.STONE.defaultBlockState(),
                Blocks.OAK_PLANKS.defaultBlockState(),
                Blocks.WATER.defaultBlockState()}) {
            if (CampTerrainRules.isReplaceableSoft(blocked)) {
                throw new IllegalStateException("твёрдый блок или жидкость нельзя заполнять: " + blocked);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty3x3x3", timeoutTicks = 40)
    public void blended_surface_hits_both_ends(GameTestHelper helper) {
        int courtyard = 64;
        int natural = 70;
        if (CampTerrainRules.blendedSurfaceY(courtyard, natural, 0.0D) != courtyard) {
            throw new IllegalStateException("на периметре высота должна быть уровнем двора");
        }
        if (CampTerrainRules.blendedSurfaceY(courtyard, natural, 1.0D) != natural) {
            throw new IllegalStateException("на краю высота должна быть уровнем местности");
        }
        // Половина пути — ровно середина между двором и местностью.
        int middle = CampTerrainRules.blendedSurfaceY(courtyard, natural, 0.5D);
        int expectedMiddle = (courtyard + natural) / 2;
        if (middle != expectedMiddle) {
            throw new IllegalStateException("середина перехода посчитана неверно: " + middle
                    + " вместо " + expectedMiddle);
        }
        // Обратное направление: местность ниже двора тоже ведёт плавно вниз.
        if (CampTerrainRules.blendedSurfaceY(natural, courtyard, 0.0D) != natural
                || CampTerrainRules.blendedSurfaceY(natural, courtyard, 1.0D) != courtyard) {
            throw new IllegalStateException("переход вниз посчитан неверно");
        }
        helper.succeed();
    }
}
