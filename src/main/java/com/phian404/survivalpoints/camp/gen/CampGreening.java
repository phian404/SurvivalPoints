package com.phian404.survivalpoints.camp.gen;

import com.phian404.survivalpoints.camp.CampTents;
import com.phian404.survivalpoints.camp.layout.CampModuleGrid;
import com.phian404.survivalpoints.camp.layout.CampShape;
import com.phian404.survivalpoints.camp.site.CampSitePlanner;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/**
 * Зелень лагеря: дерево-модуль и костная мука по двору.
 *
 * <p>Двор после генерации — ровная площадка с дорожками: трава на ней есть,
 * но она такая же, как за забором, и лагерь читается вырубкой. Здесь двор
 * оживает: в южном углу, противоположном вышке, встаёт дерево по биому, а по
 * остальной территории проходит костная мука — она поднимает траву и цветы
 * только там, где уже лежит дёрн, поэтому дорожки, пашня и полы модулей
 * остаются нетронутыми.
 *
 * <p>Всё делается одним детерминированным {@link RandomSource} от центра
 * лагеря: повторная генерация того же места даёт тот же рисунок зелени, а
 * сервер не зависит от глобального сида мира.
 */
public final class CampGreening {

    /** Сколько раз пробуем прорастить саженец, прежде чем ставить своё дерево. */
    private static final int SAPLING_TRIES = 12;

    /** Сколько клеток двора получают костную муку за один лагерь. */
    private static final int BONEMEAL_BUDGET = 26;

    /** Доля клеток с дёрном, до которых доходит костная мука. */
    private static final float BONEMEAL_CHANCE = 0.16F;

    private CampGreening() {
    }

    /**
     * Озеленить готовый лагерь.
     *
     * <p>Вызывается последним, когда уже стоят модули, палатки, дорожки и
     * костёр: иначе мука проросла бы сквозь них, а дерево заняло бы место
     * будущей постройки.
     *
     * @param level серверный уровень
     * @param plan  план застройки
     */
    public static void apply(ServerLevel level, CampSitePlanner.Plan plan) {
        RandomSource random = RandomSource.create(plan.getCenter().asLong() ^ 0x5EEDL);
        plantTree(level, plan, random);
        greenCourtyard(level, plan, random);
        // Мулка поднимает и высокую траву: два блока в лагере читаются как
        // бурьян, а не как ухоженный двор. Верхняя половина снимается, нижняя
        // становится обычной травой — рисунок остаётся, высота уходит.
        trimTallGrass(level, plan);
        // И под палатками: их полотно три на три, и трава, поднятая мукой или
        // стоявшая на дёрне до генерации, читается как бугор сквозь полог.
        clearTentFloor(level, plan);
    }

    /**
     * Посадить дерево в площадке-модуле.
     *
     * <p>Площадка — пять на пять клеток в южном углу двора, ствол по центру.
     * Порода берётся из биома: тайга даёт ель, лес — дуб или берёзу, саванна —
     * акацию, джунгли — тропическое дерево. Пустыня и бадленды дерева не
     * получают вовсе: там встаёт сухой куст, иначе саженец сгорел бы на песке.
     *
     * <p>Саженец проращивается костной мукой — так дерево вырастает ровно
     * такое, какое выросло бы в этом биоме. Если место почему-то не приняло
     * саженец (тесно, нет света), ставится простое дерево вручную: пустой
     * модуль читается как ошибка генерации, а кривое дерево — как лес.
     */
    private static void plantTree(ServerLevel level, CampSitePlanner.Plan plan, RandomSource random) {
        if (plan.getWatchtowerLayout() == null || !plan.hasTreeModule()) {
            return;
        }
        CampShape.Rect plot = CampModuleGrid.treePlot(plan.getShape(),
                plan.getWatchtowerLayout().side(), plan.getTentOriginZ());
        int localX = plot.x() + plot.width() / 2;
        int localZ = plot.z() + plot.depth() / 2;
        BlockPos stem = plan.localToWorld(localX, localZ, plan.getFloorY());
        // В клетке ствола часто стоит высокая трава, папоротник или снег от
        // генерации мира. Это не помеха дереву, и выходить из-за них нельзя:
        // модуль оставался пустым, а трава на его клетке — обычной. Снимаем
        // зелень и сажаем; отказываемся только от настоящего блока — чужой
        // постройки или ствола соседа.
        if (!clearStemCell(level, stem)) {
            return;
        }
        Block sapling = saplingFor(level, stem);
        if (sapling == null) {
            level.setBlock(stem, Blocks.DEAD_BUSH.defaultBlockState(), Block.UPDATE_CLIENTS);
            return;
        }
        level.setBlock(stem, sapling.defaultBlockState(), Block.UPDATE_CLIENTS);
        for (int attempt = 0; attempt < SAPLING_TRIES; attempt++) {
            if (!level.getBlockState(stem).is(sapling)) {
                return;
            }
            if (!grow(level, stem, random)) {
                break;
            }
        }
        if (level.getBlockState(stem).is(sapling)) {
            placeSimpleTree(level, stem, sapling);
        }
    }

    /**
     * Освободить клетку ствола от травы и снега.
     *
     * <p>Ванильный тег {@code replaceable_by_trees} — это ровно та зелень,
     * которую дерево замещает само: трава, папоротник, высокие виды, куст.
     * Снежный слой в тег не входит, но саженцу он тоже не мешает.
     *
     * @param level серверный уровень
     * @param stem  клетка ствола
     * @return {@code true}, если клетка свободна или освобождена
     */
    private static boolean clearStemCell(ServerLevel level, BlockPos stem) {
        BlockState state = level.getBlockState(stem);
        if (state.isAir()) {
            return true;
        }
        if (!state.is(BlockTags.REPLACEABLE_BY_TREES) && !state.is(Blocks.SNOW)) {
            return false;
        }
        // Высокая трава и папоротник занимают две клетки: destroyBlock снёс бы
        // верхнюю половину только с игроком, поэтому снимаем обе сами.
        if (state.getBlock() instanceof DoublePlantBlock
                && state.hasProperty(DoublePlantBlock.HALF)) {
            BlockPos pair = state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER
                    ? stem.below() : stem.above();
            level.setBlock(pair, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        level.setBlock(stem, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        return true;
    }

    /**
     * Порода дерева по биому.
     *
     * @return саженец или {@code null}, если в этом биоме деревьев нет
     */
    private static Block saplingFor(ServerLevel level, BlockPos pos) {
        Holder<Biome> biome = level.getBiome(pos);
        if (biome.is(BiomeTags.IS_BADLANDS) || biome.is(Biomes.DESERT)
                || biome.is(Biomes.BEACH) || biome.is(Biomes.SNOWY_BEACH)
                || biome.is(Biomes.STONY_SHORE)) {
            return null;
        }
        if (biome.is(BiomeTags.IS_TAIGA) || biome.is(Biomes.GROVE)
                || biome.is(Biomes.SNOWY_PLAINS) || biome.is(Biomes.SNOWY_SLOPES)) {
            return Blocks.SPRUCE_SAPLING;
        }
        if (biome.is(Biomes.BIRCH_FOREST) || biome.is(Biomes.OLD_GROWTH_BIRCH_FOREST)) {
            return Blocks.BIRCH_SAPLING;
        }
        if (biome.is(BiomeTags.IS_JUNGLE) || biome.is(Biomes.BAMBOO_JUNGLE)) {
            return Blocks.JUNGLE_SAPLING;
        }
        if (biome.is(BiomeTags.IS_SAVANNA)) {
            return Blocks.ACACIA_SAPLING;
        }
        if (biome.is(Biomes.CHERRY_GROVE)) {
            return Blocks.CHERRY_SAPLING;
        }
        if (biome.is(Biomes.SWAMP) || biome.is(Biomes.MANGROVE_SWAMP)) {
            return Blocks.OAK_SAPLING;
        }
        // Тёмный лес даёт дуб: у тёмного дуба ствол два на два, и в модуль
        // пять на пять он не встаёт — крона съела бы забор.
        return Blocks.OAK_SAPLING;
    }

    /**
     * Костная мука по двору.
     *
     * <p>Проход идёт по клеткам формы, а не по квадрату: за забором трава
     * остаётся нетронутой, и граница лагеря читается по зелени. Мука ложится
     * только на дёрн, поэтому пашня фермы, дорожки и полы модулей пропускаются
     * сами собой — на них либо другой блок, либо сверху уже что-то стоит.
     */
    private static void greenCourtyard(ServerLevel level, CampSitePlanner.Plan plan,
                                       RandomSource random) {
        int budget = BONEMEAL_BUDGET;
        for (int[] cell : plan.getShape().cells()) {
            if (budget <= 0) {
                return;
            }
            BlockPos above = plan.localToWorld(cell[0], cell[1], plan.getFloorY());
            if (!level.getBlockState(above).isAir()) {
                continue;
            }
            if (CampTents.underTent(level, above)) {
                // Под пологом палатки муку не тратим: клетка занята её следом,
                // и выросшую там траву всё равно пришлось бы убрать.
                continue;
            }
            BlockPos ground = above.below();
            if (!level.getBlockState(ground).is(Blocks.GRASS_BLOCK)) {
                continue;
            }
            if (random.nextFloat() > BONEMEAL_CHANCE) {
                continue;
            }
            grow(level, ground, random);
            budget--;
        }
    }

    /**
     * Снять высокую траву: верхняя половина в воздух, нижняя — в обычную траву.
     *
     * <p>Костная мука поднимает {@code tall_grass} двумя блоками, и такой
     * куст закрывает обзор через двор. Проверяется весь двор, а не только
     * клетки, получившие муку: куст вырастает и на соседних клетках, а
     * повторная генерация могла оставить его от прошлого прохода.
     *
     * @param level серверный уровень
     * @param plan  план застройки
     */
    private static void trimTallGrass(ServerLevel level, CampSitePlanner.Plan plan) {
        int floorY = plan.getFloorY();
        for (int[] cell : plan.getShape().cells()) {
            for (int dy = 0; dy <= 1; dy++) {
                BlockPos pos = plan.localToWorld(cell[0], cell[1], floorY + dy);
                BlockState state = level.getBlockState(pos);
                if (!state.is(Blocks.TALL_GRASS)) {
                    continue;
                }
                boolean lower = state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.LOWER;
                level.setBlock(pos, lower ? Blocks.GRASS.defaultBlockState()
                        : Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    /**
     * Убрать траву из-под палаток.
     *
     * <p>Палатка — один блок-якорь, полотно которого растянуто на три клетки в
     * каждую сторону. Трава под пологом не видна как трава: она пробивается
     * сквозь ткань бугром. Костная мука такие клетки пропускает, но дёрн мог
     * прийти с травой ещё из рельефа, поэтому здесь она снимается у всех
     * палаток, вместе с уже укороченной {@link #trimTallGrass}.
     *
     * @param level уровень
     * @param plan  план застройки
     */
    private static void clearTentFloor(ServerLevel level, CampSitePlanner.Plan plan) {
        int floorY = plan.getFloorY();
        for (int[] cell : plan.getShape().cells()) {
            BlockPos floor = plan.localToWorld(cell[0], cell[1], floorY);
            if (!CampTents.underTent(level, floor)) {
                continue;
            }
            for (int dy = 0; dy <= 1; dy++) {
                BlockPos pos = floor.above(dy);
                BlockState state = level.getBlockState(pos);
                if (state.is(Blocks.GRASS) || state.is(Blocks.FERN)) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    /**
     * Применить костную муку к блоку.
     *
     * <p>Через {@link BonemealableBlock}, а не расстановкой цветов руками:
     * так работает ванильная логика — трава поднимается пучками, цветы
     * выбираются по биому, а на песке и камне ничего не появляется.
     *
     * @return {@code true}, если блок принял муку
     */
    private static boolean grow(ServerLevel level, BlockPos pos, RandomSource random) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof BonemealableBlock bonemeal)) {
            return false;
        }
        if (!bonemeal.isValidBonemealTarget(level, pos, state, level.isClientSide)) {
            return false;
        }
                // В 1.20.1 performBonemeal объявлен void: приняла ли блок мука, видно по
        // isValidBonemealTarget, а выросло ли дерево — по самому саженцу.
        bonemeal.performBonemeal(level, random, pos, state);
        return true;

    }

    /**
     * Простое дерево вместо не проросшего саженца.
     *
     * <p>Ствол в четыре блока и два яруса листвы: крона пять на пять и три на
     * три. Порода сохраняется — бревно и листва берутся из саженца, поэтому
     * ель в тайге остаётся елью.
     */
    private static void placeSimpleTree(ServerLevel level, BlockPos stem, Block sapling) {
        Block log = logFor(sapling);
        Block leaves = leavesFor(sapling);
        level.setBlock(stem, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        int height = 4;
        for (int i = 0; i < height; i++) {
            level.setBlock(stem.above(i), log.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        BlockPos crown = stem.above(height - 1);
        for (int dy = 0; dy <= 1; dy++) {
            int radius = dy == 0 ? 2 : 1;
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (dx == 0 && dz == 0 && dy == 0) {
                        continue;
                    }
                    BlockPos leaf = crown.offset(dx, dy, dz);
                    if (level.getBlockState(leaf).isAir()) {
                        level.setBlock(leaf, leaves.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
        level.setBlock(crown.above(2), leaves.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    private static Block logFor(Block sapling) {
        if (sapling == Blocks.SPRUCE_SAPLING) {
            return Blocks.SPRUCE_LOG;
        }
        if (sapling == Blocks.BIRCH_SAPLING) {
            return Blocks.BIRCH_LOG;
        }
        if (sapling == Blocks.JUNGLE_SAPLING) {
            return Blocks.JUNGLE_LOG;
        }
        if (sapling == Blocks.ACACIA_SAPLING) {
            return Blocks.ACACIA_LOG;
        }
        if (sapling == Blocks.CHERRY_SAPLING) {
            return Blocks.CHERRY_LOG;
        }
        return Blocks.OAK_LOG;
    }

    private static Block leavesFor(Block sapling) {
        if (sapling == Blocks.SPRUCE_SAPLING) {
            return Blocks.SPRUCE_LEAVES;
        }
        if (sapling == Blocks.BIRCH_SAPLING) {
            return Blocks.BIRCH_LEAVES;
        }
        if (sapling == Blocks.JUNGLE_SAPLING) {
            return Blocks.JUNGLE_LEAVES;
        }
        if (sapling == Blocks.ACACIA_SAPLING) {
            return Blocks.ACACIA_LEAVES;
        }
        if (sapling == Blocks.CHERRY_SAPLING) {
            return Blocks.CHERRY_LEAVES;
        }
        return Blocks.OAK_LEAVES;
    }
}
