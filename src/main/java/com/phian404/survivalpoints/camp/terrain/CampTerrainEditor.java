package com.phian404.survivalpoints.camp.terrain;

import com.phian404.survivalpoints.camp.CampTuning;
import com.phian404.survivalpoints.camp.layout.CampEdgeProfile;
import com.phian404.survivalpoints.camp.layout.CampPerimeterLayout;
import com.phian404.survivalpoints.camp.site.CampSitePlanner;

import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import static com.phian404.survivalpoints.camp.terrain.CampTerrainRules.fillEdgeColumn;
import static com.phian404.survivalpoints.camp.terrain.CampTerrainRules.isNaturalTerrain;
import static com.phian404.survivalpoints.camp.terrain.CampTerrainRules.isReplaceableSoft;
import static com.phian404.survivalpoints.camp.terrain.CampTerrainRules.probeOuterTerrainY;

/**
 * Рельеф вокруг лагеря: полоса перехода и коридор подхода к воротам.
 *
 * <p>Отдельно от {@link CampGenerator} потому, что это единственная часть
 * подготовки площадки, которая меняет блоки за пределами двора и опирается
 * на пробы местности. Чистая арифметика правил «сколько поднять или срезать
 * за кольцо» живёт в {@link CampEdgeProfile} и проверяется JUnit-тестом.
 */
public final class CampTerrainEditor {

    /**
     * Требуемая свободная высота коридора в блоках.
     *
     * <p>2 блока — минимум, при котором игрок ростом 1.8 проходит пешком,
     * не пригибаясь и не задевая головой блок над поверхностью.
     */
    private static final int GATE_ACCESS_HEIGHT = 2;

    /**
     * Минимальный перепад, при котором вообще строится переход.
     *
     * <p>Один блок игрок переступает без всякой подготовки. Если строить
     * интерполяцию при перепаде в 1 блок, округление поднимает первое кольцо
     * на уровень двора и добавляет уступ там, где местность была ровной.
     */
    private static final int EDGE_MIN_TRANSITION_DROP = 1;

    /**
     * Минимальная видимая высота стены над внешней поверхностью у периметра.
     *
     * <p>Считается от верхнего сплошного блока периметра ({@code floorY + 1}).
     * Два блока — порог, ниже которого игрок с внешней земли перепрыгивает
     * периметр: запрыгнуть можно на блок выше уровня опоры, поэтому внешняя
     * поверхность у стены не должна подниматься выше яруса двора.
     */
    private static final int WALL_OUTER_MIN_EXPOSURE = 2;

    private CampTerrainEditor() {
    }

    /**
     * Подготовить край площадки и подход к воротам.
     *
     * <p>Задача перехода — не дать двору обрываться ступенькой в поле.
     * Плоский вал по всему контуру не подходит: он превращает окрестность в
     * насыпную платформу с резкой квадратной границей. Вместо этого высота
     * каждой внешней клетки считается отдельно: чем дальше клетка от
     * периметра, тем ближе её поверхность к настоящему рельефу этой
     * местности. На самом периметре поверхность равна двору, у внешней
     * границы полосы — медиане проб окружающего рельефа, между ними —
     * линейная интерполяция и потолок в один блок на клетку.
     *
     * <p>Ширина полосы тоже не постоянна: клетка, чей собственный рельеф уже
     * лежит на уровне двора, не требует перехода и не обрабатывается. Для
     * клеток внутри периметра ничего не меняется — там рельеф выровнен
     * заранее в {@link CampGenerator#prepareTerrain}.
     *
     * <p>Подход к воротам — коридор шириной
     * {@link CampSitePlanner#APPROACH_WIDTH} блока наружу от ворот. Его рельеф
     * не перестраивается: срезается только грунт,
     * физически перекрывающий вход, и над поверхностью освобождается
     * {@link #GATE_ACCESS_HEIGHT} блока под рост игрока.
     *
     * @param level серверный уровень
     * @param plan  план
     * @param trees решение по деревьям
     */
    public static void prepareEdges(ServerLevel level, CampSitePlanner.Plan plan,
                             CampTrees.TreeDecision trees) {
        int floorY = plan.getFloorY();
        int margin = CampTuning.CAMP_CLEAR_MARGIN;
        int half = plan.getRadius();

        BlockPos gate = plan.getGatePos();
        Direction facing = plan.getGateFacing();
        int halfWidth = CampSitePlanner.APPROACH_WIDTH / 2;

        // Переход строится по шагам от периметра наружу: первое кольцо
        // повторяет уровень двора, последнее совпадает с рельефом местности.
        // Клетки коридора у ворот пропускаются: у них своя обработка ниже,
        // иначе проход начал бы проседать вместе с пологим склоном.
        for (int step = 1; step <= margin; step++) {
            int ringMinX = plan.getCenter().getX() - half - step;
            int ringMaxX = plan.getCenter().getX() + half + step;
            int ringMinZ = plan.getCenter().getZ() - half - step;
            int ringMaxZ = plan.getCenter().getZ() + half + step;

            blendRing(level, plan, floorY, step, margin, ringMinX, ringMaxX,
                    ringMinZ, ringMaxZ, gate, facing, halfWidth);
        }

        // Подход к воротам: поверхность ведётся от порога двора наружу с
        // перепадом не более блока на клетку. Высокие выступы срезаются,
        // провалы подсыпаются ровно настолько, чтобы шаг остался проходимым.
        prepareApproachCorridor(level, gate, facing, floorY, halfWidth, margin, trees);
    }

    /**
     * Выровнять коридор подхода к воротам по допустимому перепаду.
     *
     * <p>Обработка идёт строками от ворот наружу, поэтому высота каждой
     * клетки ограничена высотой предыдущей строки в той же колонке X: вверх
     * и вниз не более одного блока. Готовой лестницы не строится — уровень
     * каждой клетки выводится из её собственного рельефа, а исправляется
     * только то, что нарушает проходимость.
     *
     * <p>Верхняя граница — уровень поверхности двора
     * ({@code floorY - 1}): подход не поднимается выше порога, иначе у входа
     * появилась бы ступенька. Низины подсыпаются мягким материалом, твёрдые
     * блоки и объекты с {@code BlockEntity} обрывают подсыпку и срез.
     *
     * @param level     серверный уровень
     * @param gate      центральная клетка ворот
     * @param facing    направление ворот наружу
     * @param floorY    уровень пола двора
     * @param halfWidth половина ширины коридора
     * @param margin    глубина коридора в клетках
     * @param trees     решение по деревьям
     */
    private static void prepareApproachCorridor(ServerLevel level, BlockPos gate, Direction facing,
                                                int floorY, int halfWidth, int margin,
                                                CampTrees.TreeDecision trees) {
        int courtyardY = floorY - 1;
        Direction lateral = facing.getClockWise();
        int[] previous = new int[halfWidth * 2 + 1];
        Arrays.fill(previous, courtyardY);
        for (int step = 1; step <= margin; step++) {
            for (int offset = -halfWidth; offset <= halfWidth; offset++) {
                int x = gate.getX() + facing.getStepX() * step
                        + lateral.getStepX() * offset;
                int z = gate.getZ() + facing.getStepZ() * step
                        + lateral.getStepZ() * offset;
                int index = offset + halfWidth;
                int surfaceY = approachSurfaceY(level, x, z, previous[index], courtyardY);
                previous[index] = surfaceY;
                clearApproachHeadroom(level, x, z, surfaceY, trees);
            }
        }
    }

    /**
     * Привести одну клетку коридора к допустимому перепаду.
     *
     * <p>Клетка сохраняет свой рельеф, если он укладывается в интервал
     * {@code [previous - 1, previous + 1]} и не поднимается выше порога
     * двора. Иначе снимается только естественный грунт выше верхней границы
     * или подсыпается мягкий материал до нижней.
     *
     * @param level     серверный уровень
     * @param x         координата
     * @param z         координата
     * @param previousY поверхность предыдущей строки коридора
     * @param courtyardY уровень поверхности двора (верхняя граница)
     * @return фактический уровень поверхности после правки
     */
    private static int approachSurfaceY(ServerLevel level, int x, int z, int previousY,
                                        int courtyardY) {
        int groundY = CampTerrainProbe.findGroundY(level, x, z);
        if (groundY == CampTerrainProbe.FLUID_FOUND || groundY == CampTerrainProbe.NO_GROUND) {
            // Жидкость или пустота: рельеф не трогается, опорой для следующей
            // клетки остаётся предыдущий уровень.
            return previousY;
        }
        // Тот же предел шага, что и в оценке ориентации: иначе выбранная
        // сторона оценивалась бы по одним правилам, а строилась по другим.
        int maxY = Math.min(previousY + CampSitePlanner.APPROACH_STEP_LIMIT, courtyardY);
        int minY = previousY - CampSitePlanner.APPROACH_STEP_LIMIT;
        if (groundY > maxY) {
            return cutDownTo(level, x, z, groundY, maxY);
        }
        if (groundY < minY) {
            return raiseApproachColumn(level, x, z, groundY, minY);
        }
        return groundY;
    }

    /**
     * Подсыпать низину коридора до нижней допустимой границы.
     *
     * <p>Подсыпка минимальна: она возвращает только недостающую разницу и не
     * заваливает коридор до уровня двора. Твёрдый блок или объект с
     * {@code BlockEntity} останавливает подсыпку — чужие постройки не
     * разрушаются и не засыпаются.
     *
     * @param level   серверный уровень
     * @param x       координата
     * @param z       координата
     * @param groundY текущий уровень поверхности
     * @param targetY уровень, до которого нужно поднять клетку
     * @return фактический уровень поверхности после подсыпки
     */
    private static int raiseApproachColumn(ServerLevel level, int x, int z, int groundY, int targetY) {
        BlockState surface = level.getBlockState(new BlockPos(x, groundY, z));
        int reached = groundY;
        for (int y = groundY + 1; y <= targetY; y++) {
            BlockPos pos = new BlockPos(x, y, z);
            if (level.getBlockEntity(pos) != null || !isReplaceableSoft(level.getBlockState(pos))) {
                break;
            }
            level.setBlock(pos, y == targetY ? surface : Blocks.DIRT.defaultBlockState(),
                    Block.UPDATE_CLIENTS);
            reached = y;
        }
        return reached;
    }

    /**
     * Клетка, принадлежащая коридору подхода к воротам.
     *
     * <p>Коридор начинается сразу за плоскостью ворот и уходит наружу на
     * ширину полосы перехода, по ширине равнясь проёму ворот. Клетки
     * проецируются на направление ворот и на перпендикулярную ось, поэтому
     * проверка не зависит от того, куда смотрят ворота.
     *
     * @param gate      центральная клетка ворот
     * @param facing    направление ворот наружу
     * @param halfWidth половина ширины коридора
     * @param margin    глубина коридора в клетках
     * @param x         проверяемая координата
     * @param z         проверяемая координата
     * @return {@code true}, если клетка входит в коридор
     */
    private static boolean isGateAccessCell(BlockPos gate, Direction facing, int halfWidth,
                                            int margin, int x, int z) {
        return CampPerimeterLayout.isGateAccessCell(gate.getX(), gate.getZ(),
                facing.getStepX(), facing.getStepZ(), halfWidth, margin, x, z);
    }

    /**
     * Обработать одно кольцо перехода вокруг площадки.
     *
     * <p>Кольцо — это рамка на расстоянии {@code step} от периметра. Ниже
     * двора переход подсыпает низину, выше — срезает естественный грунт до
     * безопасной высоты. Без среза земля подходила бы к стене вплотную на
     * уровне двора, и периметр перепрыгивался бы снаружи.
     *
     * <p>Срез выполняется только в полосе перехода: за её внешней границей
     * рельеф остаётся исходным. Высота, до которой срезается кольцо, растёт
     * на блок за кольцо, поэтому у стены остаётся ровный откос, а не обрыв.
     *
     * <p>Высота считается в уровнях блоков: и двор, и местность задаются
     * ярусом грунта, а не ярусом воздуха над ним. Смешение этих систем давало
     * постоянный лишний блок на внешнем кольце.
     *
     * @param level  серверный уровень
     * @param plan   план застройки
     * @param floorY уровень пола двора
     * @param step   номер кольца от периметра (1..margin)
     * @param margin ширина полосы перехода в клетках
     * @param minX   минимальная координата рамки
     * @param maxX   максимальная координата рамки
     * @param minZ   минимальная координата рамки
     * @param maxZ   максимальная координата рамки
     * @param gate   центральная клетка ворот
     * @param facing направление ворот наружу
     * @param halfWidth половина ширины коридора подхода
     */
    private static void blendRing(ServerLevel level, CampSitePlanner.Plan plan, int floorY,
                                  int step, int margin, int minX, int maxX,
                                  int minZ, int maxZ, BlockPos gate, Direction facing,
                                  int halfWidth) {
        // Уровень грунта двора. Блок поверхности лежит на floorY - 1, и все
        // дальнейшие сравнения ведутся именно в этих координатах.
        int courtyardY = floorY - 1;
        // Предел, до которого внешняя поверхность вправе подниматься у стены:
        // в этом случае видимый выступ стены над землёй равен
        // WALL_OUTER_MIN_EXPOSURE, и периметр нельзя перепрыгнуть снаружи.
        int maxOuterY = CampEdgeProfile.maxOuterY(floorY, WALL_OUTER_MIN_EXPOSURE);

        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                // Внутри рамки рельеф уже выровнен в prepareTerrain, повторно
                // его трогать нельзя: затёрся бы восстановленный дёрн.
                boolean onRing = x == minX || x == maxX || z == minZ || z == maxZ;
                if (!onRing) {
                    continue;
                }
                if (isGateAccessCell(gate, facing, halfWidth, margin, x, z)) {
                    continue;
                }

                int distX = x - plan.getCenter().getX();
                int distZ = z - plan.getCenter().getZ();
                int naturalY = probeOuterTerrainY(level, plan.getCenter(), distX, distZ,
                        plan.getRadius(), margin);
                // Фактическая высота именно этой колонки. Проба снаружи
                // описывает местность на удалении и локальный выступ из дёрна
                // не видит: при низких пробах колонка считалась «нормальной»
                // и не обрабатывалась вовсе.
                int localGroundY = CampTerrainProbe.findGroundY(level, x, z);
                boolean localKnown = localGroundY != CampTerrainProbe.FLUID_FOUND
                        && localGroundY != CampTerrainProbe.NO_GROUND;
                // Для решения о срезе берётся более высокая из двух оценок:
                // локальный выступ срезается независимо от того, что проба
                // показала низкую местность.
                int outerY = localKnown ? Math.max(naturalY, localGroundY) : naturalY;
                if (outerY > maxOuterY) {
                    // Рельеф не ниже стены: без среза земля подходила бы
                    // к периметру на высоту, с которой игрок запрыгивает
                    // внутрь. Снимается только естественный грунт и только
                    // в полосе перехода — за ней рельеф не меняется.
                    int targetY = CampEdgeProfile.cutTargetY(courtyardY, outerY, step, margin);
                    cutEdgeColumn(level, x, z, targetY);
                    continue;
                }
                // Перепад в один блок игрок переступает сам: переход только
                // добавил бы уступ там, где местность была ровной.
                if (CampEdgeProfile.skipsTransition(courtyardY, naturalY, EDGE_MIN_TRANSITION_DROP)) {
                    continue;
                }
                int targetY = CampEdgeProfile.fillTargetY(courtyardY, naturalY, step, margin);
                fillEdgeColumn(level, x, z, targetY);
            }
        }
    }

    /**
     * Срезать естественный грунт кольца до безопасной высоты.
     *
     * <p>Снимается только природный материал ({@link CampTerrainRules#isNaturalTerrain}):
     * рукотворный блок обрывает срез, поэтому постройка у лагеря остаётся
     * нетронутой. Ярус {@code targetY} сохраняется как новая поверхность.
     *
     * @param level   серверный уровень
     * @param x       координата
     * @param z       координата
     * @param targetY уровень, который остаётся поверхностью
     * @return фактический уровень поверхности после среза
     */
    private static int cutEdgeColumn(ServerLevel level, int x, int z, int targetY) {
        int groundY = CampTerrainProbe.findGroundY(level, x, z);
        if (groundY == CampTerrainProbe.FLUID_FOUND || groundY == CampTerrainProbe.NO_GROUND) {
            return groundY;
        }
        if (groundY <= targetY) {
            return groundY;
        }
        return cutDownTo(level, x, z, groundY, targetY);
    }

    /**
     * Срезать грунт до допустимого уровня.
     *
     * <p>Сверху вниз снимается только природный материал
     * ({@link CampTerrainRules#isNaturalTerrain}): рукотворный блок обрывает срез, чтобы
     * подготовка подхода не разрушила чужую постройку.
     *
     * <p>Уровень {@code limitY} остаётся занятым: цикл снимает блоки строго
     * выше него. Именно этот оставшийся блок служит поверхностью прохода,
     * поэтому срез не оставляет провала на лишний блок.
     *
     * @param level   серверный уровень
     * @param x       координата
     * @param z       координата
     * @param groundY текущий ярус поверхности
     * @param limitY  уровень, который сохраняется как поверхность
     * @return фактический уровень поверхности после среза
     */
    private static int cutDownTo(ServerLevel level, int x, int z, int groundY, int limitY) {
        int surfaceY = groundY;
        for (int y = groundY; y > limitY; y--) {
            BlockPos pos = new BlockPos(x, y, z);
            if (!isNaturalTerrain(level.getBlockState(pos))) {
                break;
            }
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            surfaceY = y - 1;
        }
        return surfaceY;
    }

    /**
     * Освободить место над поверхностью прохода.
     *
     * <p>Игрок занимает почти два блока, поэтому над поверхностью
     * расчищается мягкая растительность. Твёрдый рукотворный блок остаётся:
     * коридор не должен сносить постройки.
     *
     * <p>Брёвна и листва удаляются только по решению планировщика деревьев:
     * сохранённое дерево у ворот не должно терять часть ствола от расчистки
     * коридора.
     *
     * @param level    серверный уровень
     * @param x        координата
     * @param z        координата
     * @param surfaceY уровень поверхности, от которого считается высота
     * @param trees    решение по деревьям
     */
    private static void clearApproachHeadroom(ServerLevel level, int x, int z, int surfaceY,
                                              CampTrees.TreeDecision trees) {
        int top = surfaceY + GATE_ACCESS_HEIGHT;
        for (int y = surfaceY + 1; y <= top; y++) {
            BlockPos pos = new BlockPos(x, y, z);
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }
            if (state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES)) {
                if (trees.canClear(pos)) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
                continue;
            }
            if (isReplaceableSoft(state)) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }
}
