package com.phian404.survivalpoints.camp.terrain;

import com.phian404.survivalpoints.camp.CampTuning;
import com.phian404.survivalpoints.camp.site.CampSitePlanner;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

/**
 * Деревья в зоне подготовки лагеря: обнаружение, разбор и снос.
 *
 * <p>Вынесено из {@code CampGenerator}: разбор дерева не знает ни о плане
 * застройки, ни о блоках лагеря, поэтому живёт отдельно от постановки блоков.
 * Наружу выходит единственное решение {@link TreeDecision}, по которому
 * остальная подготовка понимает, какие блоки можно удалять.
 */
public final class CampTrees {

    /**
     * Запас поиска стволов за границей полосы подготовки.
     *
     * <p>Запас равен нулю: стволы ищутся ровно в зоне подготовки площадки
     * ({@link CampTuning#CAMP_CLEAR_MARGIN}). Раньше запас расширял поиск на
     * три блока наружу, и деревья сносились за пределами обрабатываемой
     * полосы — лес вырубался шире, чем лагерь меняет рельеф.
     *
     * <p>Дерево, у которого в зоне оказалась только крона, по-прежнему
     * остаётся: признак принадлежности к зоне — ствол.
     */
    private static final int TREE_DETECT_EXTRA = 0;

    /**
     * Горизонтальный радиус поиска ствола вокруг брёвен, найденных в зоне.
     *
     * <p>2 блока покрывают двуствольные породы (дуб 2×2) и стволы, которые
     * отклоняются от вертикали. Больший радиус рискую склеить соседние
     * деревья в одно.
     */
    private static final int TRUNK_SCAN_RADIUS = 2;

    /**
     * Предел блоков ствола при обходе одного дерева.
     *
     * <p>Страховка от патологий: обход не должен уходить в бесконечность на
     * повреждённом чанке или нестандартном моде.
     */
    private static final int TRUNK_BLOCK_LIMIT = 256;

    /**
     * Радиус поиска кроны вокруг ствола.
     *
     * <p>8 блоков — с запасом на крупные породы: крона обычного дуба уходит
     * от ствола не дальше 4 блоков, у большой ели — до 6.
     */
    private static final int CANOPY_SCAN_RADIUS = 8;

    /**
     * Предел блоков кроны при обходе одного дерева.
     *
     * <p>Страховка от бесконечного обхода: крупное дерево редко превышает
     * несколько сотен блоков листвы.
     */
    private static final int CANOPY_BLOCK_LIMIT = 2048;

    private CampTrees() {
    }

    /**
     * Разобрать деревья зоны подготовки и снести те, чей ствол её пересекает.
     *
     * <p>Признак принадлежности дерева к зоне — ствол, а не листва. Крона
     * широкого дерева может накрыть площадку, стоя при этом в стороне: такое
     * дерево не мешает застройке, и его нельзя сносить. Поэтому сначала
     * ищутся брёвна внутри зоны, затем от каждого бревна обходом по связности
     * восстанавливается весь ствол вместе с кроной, и только если обход
     * удался целиком, дерево удаляется — иначе оно остаётся нетронутым.
     *
     * <p>Правило «всё или ничего» принципиально: при упоре в лимит обхода
     * частичный снос оставлял в воздухе обрубок ствола или одинокую листву.
     *
     * <p>Возвращённое решение — единственный источник правды о деревьях для
     * остальной подготовки: очистка клеток и коридор ворот удаляют только
     * блоки из набора сноса, а блоки сохранённых деревьев не трогают даже
     * внутри двора.
     *
     * @param level серверный уровень
     * @param plan  план застройки
     * @return решение по деревьям: что снесено и что сохраняется
     */
    public static TreeDecision removeObstructingTrees(ServerLevel level,
                                                      CampSitePlanner.Plan plan) {
        TreeDecision decision = new TreeDecision();
        Set<BlockPos> zoneLogs = new HashSet<>();
        collectZoneLogs(level, plan, zoneLogs);
        if (zoneLogs.isEmpty()) {
            return decision;
        }
        // Сюда попадают только стволы, у которых хотя бы одно бревно лежало
        // внутри зоны. Дерево, накрывшее площадку одной кроной, в этом
        // множестве отсутствует — его не трогаем.
        Set<BlockPos> handled = new HashSet<>();
        for (BlockPos log : zoneLogs) {
            if (handled.contains(log)) {
                continue;
            }
            TreeBlocks tree = collectTree(level, log);
            // Бревна помечаются обработанными независимо от полноты: второе
            // бревно того же дерева уже не нужно обходить заново.
            handled.addAll(tree.trunk);
            // Спорная листва копится независимо от полноты дерева: после
            // сноса стволов именно она может остаться висеть в воздухе.
            decision.collectSpare(tree);
            if (!tree.complete) {
                // Сохранение — это отсутствие дерева в наборе сноса: оно
                // остаётся целиком, включая нависающую над лагерем крону.
                continue;
            }
            decision.remove(tree);
            for (BlockPos pos : tree.trunk) {
                clearTreeBlock(level, pos);
            }
            for (BlockPos pos : tree.canopy) {
                clearTreeBlock(level, pos);
            }
        }
        // Стволы уже снесены, поэтому листва без единого бревна рядом не
        // принадлежит ни одному оставшемуся дереву и висела бы в воздухе.
        for (BlockPos pos : decision.spare) {
            if (!level.getBlockState(pos).is(BlockTags.LEAVES)) {
                continue;
            }
            if (hasLogNear(level, pos)) {
                continue;
            }
            clearTreeBlock(level, pos);
        }
        return decision;
    }

    /**
     * Проверить, есть ли рядом бревно оставшегося дерева.
     *
     * <p>Область проверки — куб {@link #CANOPY_SCAN_RADIUS}: листва, у
     * которой в этом радиусе нет ни одного бревна, не принадлежит ни одному
     * стволу и должна быть удалена.
     *
     * @param level серверный уровень
     * @param pos   координата блока листвы
     * @return {@code true}, если поблизости осталось бревно
     */
    private static boolean hasLogNear(ServerLevel level, BlockPos pos) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -CANOPY_SCAN_RADIUS; dx <= CANOPY_SCAN_RADIUS; dx++) {
            for (int dy = -CANOPY_SCAN_RADIUS; dy <= CANOPY_SCAN_RADIUS; dy++) {
                for (int dz = -CANOPY_SCAN_RADIUS; dz <= CANOPY_SCAN_RADIUS; dz++) {
                    cursor.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz);
                    if (level.getBlockState(cursor).is(BlockTags.LOGS)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Собрать одно дерево: ствол и крону.
     *
     * <p>Крона обходится только у полностью собранного ствола: частичный
     * ствол означает, что принадлежность листвы дереву не установлена.
     *
     * @param level серверный уровень
     * @param start бревно, с которого начинается обход
     * @return блоки дерева и признак полноты обхода
     */
    public static TreeBlocks collectTree(ServerLevel level, BlockPos start) {
        TreeBlocks tree = new TreeBlocks();
        collectTrunk(level, start, tree);
        if (tree.complete) {
            collectCanopy(level, tree);
        }
        return tree;
    }

    /**
     * Найти все брёвна внутри зоны подготовки.
     *
     * <p>Зона подготовки — квадрат площадки плюс полоса
     * {@link CampTuning#CAMP_CLEAR_MARGIN} наружу. Дополнительный запас
     * {@link #TREE_DETECT_EXTRA} равен нулю: обнаружение стволов не выходит
     * за границу полосы, грунт и деревья обрабатываются по одной площади.
     *
     * <p>По высоте поиск идёт от минимальной высоты мира до
     * {@link CampTuning#CAMP_CLEAR_HEADROOM} над двором: ствол не может
     * начинаться ниже бедрока и не тянуться выше этой границы в зоне лагеря.
     * Колонка якоря пропускается при удалении, а не при поиске: если в
     * колонке якоря окажется бревно, его принадлежность дереву всё равно
     * нужно восстановить.
     *
     * @param level серверный уровень
     * @param plan  план застройки
     * @param out   множество, куда складываются найденные брёвна
     */
    private static void collectZoneLogs(ServerLevel level, CampSitePlanner.Plan plan,
                                        Set<BlockPos> out) {
        int margin = CampTuning.CAMP_CLEAR_MARGIN + TREE_DETECT_EXTRA;
        int floorY = plan.getFloorY();
        int minY = level.getMinBuildHeight();
        int maxY = floorY + CampTuning.CAMP_CLEAR_HEADROOM;
        int minX = plan.getCenter().getX() - plan.getRadius() - margin;
        int maxX = plan.getCenter().getX() + plan.getRadius() + margin;
        int minZ = plan.getCenter().getZ() - plan.getRadius() - margin;
        int maxZ = plan.getCenter().getZ() + plan.getRadius() + margin;

        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = minY; y <= maxY; y++) {
                    cursor.set(x, y, z);
                    if (level.getBlockState(cursor).is(BlockTags.LOGS)) {
                        out.add(cursor.immutable());
                    }
                }
            }
        }
    }

    /**
     * Восстановить ствол по связности от одного бревна.
     *
     * <p>Принадлежность блоку ствола определяется не расстоянием, а
     * соседством: обход идёт по брёвнам, у которых смещение по X и Z не
     * превышает {@link #TRUNK_SCAN_RADIUS} блоков. Это покрывает наклонные
     * стволы и двуствольные породы (дуб 2×2), но не склеивает два отдельных
     * дерева, стоящих рядом.
     *
     * <p>Набор ствола у каждого дерева свой, поэтому чужой ствол больше не
     * обрывает обход: раньше проверка по общей коллекции прекращала
     * расширение на блоке, уже собранном соседним деревом, и часть ствола
     * оставалась стоять. Если обход упёрся в {@link #TRUNK_BLOCK_LIMIT},
     * дерево помечается неполным и не удаляется вовсе.
     *
     * @param level серверный уровень
     * @param start бревно, с которого начинается обход
     * @param tree  собираемое дерево (ствол накапливается здесь)
     */
    private static void collectTrunk(ServerLevel level, BlockPos start, TreeBlocks tree) {
        Deque<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> seen = new HashSet<>();
        queue.add(start);
        while (!queue.isEmpty()) {
            if (seen.size() >= TRUNK_BLOCK_LIMIT) {
                // Обход не завершён: ствол обрезан лимитом. Такой обрубок
                // нельзя оставлять висеть, поэтому дерево не трогаем.
                tree.complete = false;
                return;
            }
            BlockPos current = queue.poll();
            if (!seen.add(current)) {
                continue;
            }
            tree.trunk.add(current);
            for (int dx = -TRUNK_SCAN_RADIUS; dx <= TRUNK_SCAN_RADIUS; dx++) {
                for (int dz = -TRUNK_SCAN_RADIUS; dz <= TRUNK_SCAN_RADIUS; dz++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        BlockPos next = current.offset(dx, dy, dz);
                        if (seen.contains(next)) {
                            continue;
                        }
                        if (level.getBlockState(next).is(BlockTags.LOGS)) {
                            queue.add(next);
                        }
                    }
                }
            }
        }
    }

    /**
     * Собрать крону вокруг ствола.
     *
     * <p>Обход начинается сразу со всех блоков ствола и идёт по связности
     * листвы. Одной связности недостаточно: у соприкасающихся деревьев кроны
     * образуют общий объём, и обход перетекал на листву соседа — её сносили,
     * а ствол соседа оставался голым. Поэтому каждый найденный блок листвы
     * дополнительно проверяется на принадлежность по расстоянию до стволов
     * ({@link #ownership}).
     *
     * <p>Допустимая область — расстояние до ближайшего бревна ствола не
     * больше {@link #CANOPY_SCAN_RADIUS}. Метрика кубическая, потому что
     * крона в Minecraft строится кубическими слоями. Куб вокруг габарита
     * ствола здесь не подходит: у высокого дерева он отсекал верхние слои
     * кроны, и после сноса ствола они оставались висеть.
     *
     * <p>Блок с неоднозначной принадлежностью просто не удаляется и не
     * продолжает обход: спорный участок остаётся у соседа. Дерево при этом
     * считается собранным — иначе в сомкнутом лесу, где чужие стволы стоят
     * на равном расстоянии почти от каждой листвы, не сносилось бы ни одно
     * дерево.
     *
     * <p>Если обход упёрся в {@link #CANOPY_BLOCK_LIMIT}, дерево помечается
     * неполным и не удаляется вовсе: частично снесённая крона оставила бы
     * висеть обрубок.
     *
     * @param level серверный уровень
     * @param tree  дерево с уже собранным стволом (крона дописывается сюда)
     */
    private static void collectCanopy(ServerLevel level, TreeBlocks tree) {
        if (tree.trunk.isEmpty()) {
            tree.complete = false;
            return;
        }
        Deque<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> visited = new HashSet<>(tree.trunk);
        queue.addAll(tree.trunk);

        while (!queue.isEmpty()) {
            if (visited.size() >= CANOPY_BLOCK_LIMIT) {
                tree.complete = false;
                return;
            }
            BlockPos current = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) {
                            continue;
                        }
                        BlockPos next = current.offset(dx, dy, dz);
                        if (visited.contains(next)) {
                            continue;
                        }
                        int ownDistance = trunkDistance(next, tree.trunk);
                        if (ownDistance > CANOPY_SCAN_RADIUS) {
                            continue;
                        }
                        if (!level.getBlockState(next).is(BlockTags.LEAVES)) {
                            continue;
                        }
                        Ownership owner = ownership(level, next, tree.trunk, ownDistance);
                        if (owner != Ownership.OWN) {
                            // Крона соседнего дерева либо спорный блок: его не
                            // удаляем вместе с этим деревом, но обход через
                            // него продолжается. Иначе листва за спорным
                            // блоком оставалась непосещённой и висела в
                            // воздухе после сноса стволов.
                            tree.spare.add(next);
                            visited.add(next);
                            queue.add(next);
                            continue;
                        }
                        visited.add(next);
                        tree.canopy.add(next);
                        queue.add(next);
                    }
                }
            }
        }
    }

    /**
     * Расстояние от блока до ближайшего бревна ствола.
     *
     * <p>Метрика кубическая (максимум из трёх разностей), как и отсечка
     * кроны: крона строится кубическими слоями, и евклидово расстояние
     * срезало бы её углы.
     *
     * @param pos   проверяемый блок
     * @param trunk бревна ствола
     * @return расстояние до ближайшего бревна, либо {@link Integer#MAX_VALUE},
     *         если ствол пуст
     */
    private static int trunkDistance(BlockPos pos, Set<BlockPos> trunk) {
        int best = Integer.MAX_VALUE;
        for (BlockPos log : trunk) {
            int distance = Math.max(Math.abs(pos.getX() - log.getX()),
                    Math.max(Math.abs(pos.getY() - log.getY()),
                            Math.abs(pos.getZ() - log.getZ())));
            if (distance < best) {
                best = distance;
            }
        }
        return best;
    }

    /**
     * Определить, принадлежит ли блок листвы обрабатываемому дереву.
     *
     * <p>Одна связность листвы ненадёжна: у соприкасающихся деревьев кроны
     * образуют общий объём, и обход перетекал на листву соседа. Поэтому блок
     * сравнивается по расстоянию до своего ствола и до ближайшего чужого
     * бревна. Поиск чужого ограничен кубом радиуса {@code ownDistance}:
     * бревно дальше этого расстояния не может оказаться ближе своего.
     *
     * <p>Равное расстояние означает, что листва одинаково удалена от двух
     * стволов, и принадлежность не установлена — такой блок остаётся на
     * месте, но снос дерева не отменяет.
     *
     * @param level       серверный уровень
     * @param pos         проверяемый блок листвы
     * @param trunk       бревна обрабатываемого ствола
     * @param ownDistance расстояние от блока до своего ствола
     * @return принадлежность блока
     */
    private static Ownership ownership(ServerLevel level, BlockPos pos, Set<BlockPos> trunk,
                                       int ownDistance) {
        int radius = Math.min(ownDistance, CANOPY_SCAN_RADIUS);
        int bestForeign = Integer.MAX_VALUE;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    BlockPos candidate = pos.offset(dx, dy, dz);
                    if (trunk.contains(candidate)) {
                        continue;
                    }
                    if (!level.getBlockState(candidate).is(BlockTags.LOGS)) {
                        continue;
                    }
                    int distance = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
                    if (distance < bestForeign) {
                        bestForeign = distance;
                    }
                }
            }
        }
        if (bestForeign > ownDistance) {
            return Ownership.OWN;
        }
        if (bestForeign == ownDistance) {
            return Ownership.AMBIGUOUS;
        }
        return Ownership.FOREIGN;
    }

    /**
     * Убрать один блок дерева, не задевая чужие объекты.
     *
     * <p>Твёрдые рукотворные блоки и блоки с {@code BlockEntity} не трогаются:
     * снос дерева не должен разрушать постройки, случайно оказавшиеся в кроне.
     *
     * @param level серверный уровень
     * @param pos   координата блока
     */
    private static void clearTreeBlock(ServerLevel level, BlockPos pos) {
        if (level.getBlockEntity(pos) != null) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (!state.is(BlockTags.LOGS) && !state.is(BlockTags.LEAVES)) {
            return;
        }
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    /**
     * Принадлежность блока листвы обрабатываемому дереву.
     */
    private enum Ownership {

        /** Блок ближе к своему стволу — его можно удалять. */
        OWN,

        /** Блок ближе к чужому стволу — это крона соседа, её не трогаем. */
        FOREIGN,

        /** Расстояния равны — блок спорный, его не трогаем. */
        AMBIGUOUS
    }

    /**
     * Блоки одного дерева и признак полноты обхода.
     *
     * <p>Коллекции принадлежат ровно одному дереву: так обход соседей не
     * обрывается на уже найденных блоках. {@code complete == false} означает,
     * что обход упёрся в лимит или встретил спорную принадлежность, и дерево
     * нельзя удалять — иначе в мире остался бы обрубок.
     */
    public static final class TreeBlocks {

        private final Set<BlockPos> trunk = new HashSet<>();
        private final Set<BlockPos> canopy = new HashSet<>();

        /**
         * Листва рядом со стволом, отброшенная как чужая или спорная.
         *
         * <p>Хранится отдельно от {@link #canopy}: она не принадлежит этому
         * дереву и не удаляется вместе с ним, но её нужно проверить после
         * сноса всех стволов.
         */
        private final Set<BlockPos> spare = new HashSet<>();

        private boolean complete = true;

        /** Бревна дерева. */
        public Set<BlockPos> getTrunk() {
            return java.util.Collections.unmodifiableSet(this.trunk);
        }

        /** Листва, принадлежащая этому дереву. */
        public Set<BlockPos> getCanopy() {
            return java.util.Collections.unmodifiableSet(this.canopy);
        }

        /** Листва, отброшенная как чужая или спорная. */
        public Set<BlockPos> getSpare() {
            return java.util.Collections.unmodifiableSet(this.spare);
        }

        /** {@code true}, если обход завершился полностью. */
        public boolean isComplete() {
            return this.complete;
        }
    }

    /**
     * Решение по деревьям зоны подготовки.
     *
     * <p>Единственный источник правды: остальная подготовка удаляет только
     * блоки из набора сноса и не трогает блоки сохранённых деревьев. Так
     * сохранённое дерево не теряет часть кроны от границы двора, а снесённое
     * удаляется целиком — включая листву за пределами зоны.
     */
    public static final class TreeDecision {

        /** Блоки деревьев, признанных подлежащими сносу. */
        private final Set<BlockPos> removeBlocks = new HashSet<>();

        /**
         * Листва, отброшенная при обходе как чужая или спорная.
         *
         * <p>Проверяется после сноса стволов: если рядом не осталось ни
         * одного бревна, листва никому не принадлежит и удаляется.
         */
        private final Set<BlockPos> spare = new HashSet<>();

        /**
         * Запомнить дерево как подлежащее сносу.
         *
         * @param tree дерево с полным обходом
         */
        private void remove(TreeBlocks tree) {
            this.removeBlocks.addAll(tree.trunk);
            this.removeBlocks.addAll(tree.canopy);
        }

        /**
         * Накопить листву, не попавшую в крону дерева.
         *
         * @param tree разобранное дерево
         */
        private void collectSpare(TreeBlocks tree) {
            this.spare.addAll(tree.spare);
        }

        /**
         * Проверить, можно ли удалять блок дерева.
         *
         * @param pos координата блока
         * @return {@code true}, если блок принадлежит снесённому дереву
         */
        public boolean canClear(BlockPos pos) {
            return this.removeBlocks.contains(pos);
        }
    }
}
