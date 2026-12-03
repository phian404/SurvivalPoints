package com.phian404.survivalpoints.camp.terrain;

import com.phian404.survivalpoints.camp.layout.CampEdgeProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;

import static com.phian404.survivalpoints.camp.CampTuning.EDGE_PROBE_STEPS;

/**
 * Правила рельефа вокруг лагеря: что считается землёй, что можно срезать
 * и подсыпать, и какой уровень местности брать за ориентир.
 *
 * <p>Отделено от {@link CampGenerator}, чтобы генерация блоков лагеря и
 * работа с окружающим рельефом не жили в одном классе: правила можно
 * проверять без постройки лагеря.
 */
public final class CampTerrainRules {
    private CampTerrainRules() {
    }

    /**
     * Медиана ярусов грунта снаружи лагеря вдоль направления «от центра наружу».
     *
     * @param level  серверный уровень
     * @param center центр лагеря
     * @param distX  смещение клетки от центра по X
     * @param distZ  смещение клетки от центра по Z
     * @param radius радиус площадки
     * @param margin ширина полосы перехода в клетках
     * @return медиана ярусов грунта снаружи или {@code center.getY() - 1},
     *         если рельеф замерить не удалось
     */
    static int probeOuterTerrainY(ServerLevel level, BlockPos center, int distX, int distZ,
                                  int radius, int margin) {
        int dirX = Integer.signum(distX);
        int dirZ = Integer.signum(distZ);
        if (dirX == 0 && dirZ == 0) {
            return center.getY() - 1;
        }
        // Проба строго за полосой перехода, в неизменённой местности.
        int baseOffset = radius + margin + 1;
        int[] samples = new int[EDGE_PROBE_STEPS];
        int count = 0;
        for (int probe = 0; probe < EDGE_PROBE_STEPS; probe++) {
            int offset = baseOffset + probe;
            int x = center.getX() + dirX * offset;
            int z = center.getZ() + dirZ * offset;
            int groundY = CampTerrainProbe.findGroundY(level, x, z);
            if (groundY == CampTerrainProbe.FLUID_FOUND
                    || groundY == CampTerrainProbe.NO_GROUND) {
                continue;
            }
            // Ярус грунта, а не ярус воздуха над ним: двор тоже считается
            // ярусом блока поверхности (floorY - 1).
            samples[count++] = groundY;
        }
        if (count == 0) {
            return center.getY() - 1;
        }
        int[] sorted = Arrays.copyOf(samples, count);
        Arrays.sort(sorted);
        return sorted[count / 2];
    }

    /**
     * Высота перехода между двором и рельефом местности.
     *
     * <p>{@code t = 0} даёт уровень двора, {@code t = 1} — уровень местности.
     * Между ними высота меняется плавно, поэтому резкой квадратной границы
     * не возникает.
     *
     * @param courtyardY уровень поверхности двора
     * @param naturalY   уровень поверхности местности
     * @param t          доля удаления от периметра (0..1)
     * @return расчётный уровень поверхности перехода
     */
    public static int blendedSurfaceY(int courtyardY, int naturalY, double t) {
        return CampEdgeProfile.blendedSurfaceY(courtyardY, naturalY, t);
    }

    /**
     * Клетка, которую подсыпка вправе занять.
     *
     * <p>Только воздух, заменяемое и неблокирующая растительность с пустой
     * жидкостью. Существующий твёрдый блок (стена, постройка) не трогается:
     * подсыпка края не должна затирать чужие объекты.
     *
     * @param state состояние проверяемой клетки
     * @return {@code true}, если клетку можно заполнить
     */
    public static boolean isReplaceableSoft(BlockState state) {
        if (!state.getFluidState().isEmpty()) {
            return false;
        }
        return state.isAir() || state.canBeReplaced() || !state.blocksMotion();
    }

    /**
     * Блок, который считается естественным рельефом.
     *
     * <p>Срез подхода вправе убирать только природный материал: почвы, песок,
     * гравий, глину, мох и базовые породы. Рукотворные блоки (булыжник,
     * кирпичи, доски) в эти теги не входят, поэтому постройка перед воротами
     * останется нетронутой.
     *
     * @param state состояние проверяемой клетки
     * @return {@code true}, если блок можно срезать как рельеф
     */
    public static boolean isNaturalTerrain(BlockState state) {
        if (!state.getFluidState().isEmpty()) {
            return false;
        }
        return state.is(BlockTags.DIRT)
                || state.is(BlockTags.SAND)
                || state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(Blocks.GRAVEL)
                || state.is(Blocks.CLAY)
                || state.is(Blocks.MOSS_BLOCK);
    }

    /**
     * Подсыпать одну клетку наружной полосы до заданного уровня.
     *
     * <p>Поднимается только воздух и заменяемое: уже стоящий грунт не
     * трогается, поэтому подсыпка не срезает естественный рельеф и не
     * заваливает растительность. Верхний блок ставится исходным
     * поверхностным блоком клетки, если он известен.
     *
     * @param level   серверный уровень
     * @param x       координата
     * @param z       координата
     * @param targetY уровень поверхности, до которого поднимается клетка
     */
    static void fillEdgeColumn(ServerLevel level, int x, int z, int targetY) {
        // Грунт ищется той же функцией, что и при съёме высот: цветы и трава
        // не считаются поверхностью, иначе подсыпка начиналась бы выше неё.
        int groundY = CampTerrainProbe.findGroundY(level, x, z);
        if (groundY == CampTerrainProbe.FLUID_FOUND || groundY == CampTerrainProbe.NO_GROUND) {
            return;
        }
        if (groundY >= targetY) {
            return;
        }
        // Верхний блок кладётся реальным поверхностным блоком колонки, а не
        // всегда травой: в песчаном биоме двор остался бы с зелёной нашлёпкой.
        BlockState surface = level.getBlockState(new BlockPos(x, groundY, z));
        for (int y = groundY + 1; y < targetY; y++) {
            BlockPos pos = new BlockPos(x, y, z);
            if (!isReplaceableSoft(level.getBlockState(pos))) {
                continue;
            }
            level.setBlock(pos, Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        BlockPos top = new BlockPos(x, targetY, z);
        if (isReplaceableSoft(level.getBlockState(top))) {
            level.setBlock(top, surface, Block.UPDATE_CLIENTS);
        }
    }
}
