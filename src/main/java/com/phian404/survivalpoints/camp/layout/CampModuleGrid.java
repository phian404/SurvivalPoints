package com.phian404.survivalpoints.camp.layout;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Раскладка модулей лагеря на сетке.
 *
 * <p>Только арифметика в клетках: ни блоков, ни уровня, ни шаблонов. Модуль
 * занимает {@link #MODULE_WIDTH} клеток и стоит на сетке с шагом {@link Layout#pitch()}:
 * при зазоре 0 соседние модули делят клетку опоры, при зазоре 1 между ними
 * остаётся свободный проход в одну клетку.
 *
 * <p>Состав лагеря выбирается сидом позиции лагеря, поэтому один и тот же
 * лагерь при повторной генерации собирается тем же.
 */
public final class CampModuleGrid {

    /** Ширина модуля в клетках: 4k+1, опоры по углам. */
    public static final int MODULE_WIDTH = 5;

    /** Шаг сетки: модуль минус общая опора, через которую стыкуются соседи. */
    public static final int PITCH = MODULE_WIDTH - 1;

    /**
     * Отступ от построек до забора в клетках, считая клетку под самим забором.
     *
     * <p>Забор встаёт на обвод двора, поэтому проход между постройкой и
     * панелью на клетку короче: при {@code 2} остаётся ровно одна свободная
     * клетка. При {@code 1} полог палатки и край крыши модуля упирались в
     * панели — забор выглядел приклеенным к постройкам.
     */
    public static final int FENCE_GAP = 2;

    /** Сторона модуля костра в центре двора. */
    public static final int CAMPFIRE_SIZE = 7;

    /** Половина модуля костра: от центра до края резерва. */
    public static final int CAMPFIRE_HALF = CAMPFIRE_SIZE / 2;

    /** Ширина перемычки между полосой построек и площадкой костра. */
    public static final int LINK_WIDTH = 3;

    /**
     * Сторона кармана под вышку и площадки под дерево.
     *
     * <p>Карман равен габариту вышки: {@value CampWatchtowerLayout#FOOTPRINT}×{@value CampWatchtowerLayout#FOOTPRINT}
     * клеток. Раньше он был глубже на две клетки и резался до зазора, поэтому
     * после {@code withGap(2)} вырастал до 8×9, а вышка 5×5 вставала в его
     * угол: позади неё оставалась полоса двора, по краям — огрызки обвода в
     * одну-две клетки, и на них появлялись вторые столбы вплотную к ногам.
     */
    public static final int POCKET_SIZE = CampWatchtowerLayout.FOOTPRINT;

    /**
     * Сторона площадки под дерево: {@value #TREE_PLOT_SIZE}×{@value #TREE_PLOT_SIZE}
     * клеток.
     *
     * <p>Пять на пять мало: ствол стоит в центре, и до забора остаётся две
     * клетки, а ванильная крона дуба или берёзы занимает две-три. Мука не
     * заменяет панели и опоры забора, поэтому листва с внешней стороны
     * срезалась. Семь клеток дают стволу три клетки запаса в каждую сторону —
     * крона любой породы лагеря влезает целиком.
     */
    public static final int TREE_PLOT_SIZE = 7;

    private CampModuleGrid() {
    }

    /**
     * Что стоит в модуле.
     *
     * <p>Вышки здесь нет: она врезана в забор и занимает место на любой
     * стене, а не клетку сетки (см. {@code CampWatchtowerLayout}).
     */
    public enum Kind {
        WORKSHOP,
        WAREHOUSE,
        STORAGE,
        FARM
    }

    /**
     * Модуль на сетке.
     *
     * @param kind  содержимое
     * @param gridX колонка сетки
     * @param gridZ строка сетки
     */
    public record Module(Kind kind, int gridX, int gridZ) {

        /** Локальная клетка северо-западного угла модуля по X. */
        public int originX() {
            return originX(PITCH);
        }

        /** Локальная клетка северо-западного угла модуля по X при шаге сетки {@code pitch}. */
        public int originX(int pitch) {
            return gridX * pitch;
        }

        /** Локальная клетка северо-западного угла модуля по Z. */
        public int originZ() {
            return originZ(PITCH);
        }

        /** Локальная клетка северо-западного угла модуля по Z при шаге сетки {@code pitch}. */
        public int originZ(int pitch) {
            return gridZ * pitch;
        }

        /** Стыкуется ли модуль с соседом по сетке через общую опору. */
        public boolean sharesPostWith(Module other) {
            return Math.abs(gridX - other.gridX) + Math.abs(gridZ - other.gridZ) == 1;
        }
    }

    /**
     * Готовый лагерь: список модулей на сетке.
     *
     * @param modules  модули в порядке постановки
     * @param westSide сторона двора, к которой прижата застройка: запад или восток
     * @param gap      свободных клеток между соседними модулями: 0 — общая опора, 1 — проход
     */
    public record Layout(List<Module> modules, boolean westSide, int gap) {

        public Layout {
            if (gap < 0 || gap > 1) {
                throw new IllegalArgumentException("зазор между модулями " + gap + " вне 0..1");
            }
            modules = List.copyOf(modules);
        }

        /** Раскладка без зазора: модули делят общую опору. */
        public Layout(List<Module> modules, boolean westSide) {
            this(modules, westSide, 0);
        }

        /**
         * Шаг сетки: модуль минус общая опора плюс проход {@link #gap}.
         *
         * <p>Свободная клетка стоит двух шагов: на один модуль отходит дальше,
         * а на второй освобождается клетка, которая при зазоре 0 была опорой.
         * Иначе «зазор 1» давал бы модули вплотную, только без общей опоры.
         */
        public int pitch() {
            return MODULE_WIDTH - 1 + gap * 2;
        }

        public boolean isEmpty() {
            return modules.isEmpty();
        }

        public int minGridX() {
            return modules.stream().mapToInt(Module::gridX).min().orElse(0);
        }

        public int minGridZ() {
            return modules.stream().mapToInt(Module::gridZ).min().orElse(0);
        }

        public int maxGridX() {
            return modules.stream().mapToInt(Module::gridX).max().orElse(0);
        }

        public int maxGridZ() {
            return modules.stream().mapToInt(Module::gridZ).max().orElse(0);
        }

        /** Габарит построек по X в клетках. */
        public int width() {
            return MODULE_WIDTH + pitch() * (maxGridX() - minGridX());
        }

        /** Габарит построек по Z в клетках. */
        public int depth() {
            return MODULE_WIDTH + pitch() * (maxGridZ() - minGridZ());
        }

        /**
         * Минимальная сторона двора: габарит плюс отступ до забора, округлённый
         * вверх до чётного — сторона периметра всегда чётная.
         */
        public int requiredSide() {
            return requiredSide(FENCE_GAP);
        }

        /**
         * Минимальная сторона двора при отступе до забора {@code gap}.
         *
         * @param gap отступ от построек до забора в клетках
         * @return чётная сторона, в которую постройки входят с этим отступом
         */
        public int requiredSide(int gap) {
            int raw = Math.max(width(), depth()) + gap * 2;
            return raw + (raw & 1);
        }

        /** Каждый модуль стыкуется с лагерем хотя бы через одного соседа. */
        public boolean isConnected() {
            if (modules.size() <= 1) {
                return true;
            }
            List<Module> reached = new ArrayList<>();
            reached.add(modules.get(0));
            boolean grown = true;
            while (grown) {
                grown = false;
                for (Module candidate : modules) {
                    if (reached.contains(candidate)) {
                        continue;
                    }
                    if (reached.stream().anyMatch(module -> module.sharesPostWith(candidate))) {
                        reached.add(candidate);
                        grown = true;
                    }
                }
            }
            return reached.size() == modules.size();
        }

        public Module ofKind(Kind kind) {
            return modules.stream().filter(module -> module.kind() == kind).findFirst().orElse(null);
        }

        /**
         * Радиус двора, при котором постройки помещаются с проходом.
         *
         * <p>Двор радиуса {@code r} занимает {@code 2r+1} клетку, поэтому
         * запрошенный радиус поднимается до ближайшего, при котором в него
         * входит {@link #requiredSide()}.
         *
         * @param requested запрошенный радиус лагеря
         * @return радиус не меньше запрошенного
         */
        /**
         * Радиус двора, при котором постройки и костёр помещаются с проходом.
         *
         * <p>Двор радиуса {@code r} занимает {@code 2r+1} клетку, поэтому
         * запрошенный радиус поднимается до ближайшего, при котором в него
         * входит {@link #requiredSide()}. Отдельно проверяется костёр в центре:
         * его резерв не должен наезжать на ряд комнат.
         *
         * @param requested запрошенный радиус лагеря
         * @return радиус не меньше запрошенного
         */
        public int requiredRadius(int requested) {
            return requiredRadius(requested, FENCE_GAP);
        }

        /**
         * Радиус двора при отступе до забора {@code gap}.
         *
         * @param requested запрошенный радиус лагеря
         * @param gap       отступ от построек до забора в клетках
         * @return радиус не меньше запрошенного
         */
        public int requiredRadius(int requested, int gap) {
            int forModules = (requiredSide(gap) + 1) / 2;
            int forCampfire = depth() + gap + CAMPFIRE_HALF;
            // Плац палаток встаёт рядом с полосой построек, а костёр — в
            // центре: чтобы палатки не легли на резерв костра, двор должен
            // быть не уже ширины плаца плюс половины резерва.
            int forTents = gap + CampTentBlock.WIDTH + CAMPFIRE_HALF;
            return Math.max(requested, Math.max(forModules, Math.max(forCampfire, forTents)));
        }

        /**
         * Клетки модулей в координатах двора.
         *
         * <p>Застройка прижата к северному краю двора и к одной из боковых
         * сторон, а не стоит по центру: перед воротами остаётся свободный
         * плац, а вход не упирается в стену первого же модуля. От забора
         * постройки отделяет {@link CampModuleGrid#FENCE_GAP}, а от костра
         * в центре — {@link CampModuleGrid#CAMPFIRE_HALF}.
         *
         * @param side сторона двора в клетках (чётная, не меньше
         *             {@link #requiredSide()})
         * @return северо-западный угол каждого модуля в клетках двора
         */
        public List<ModuleCell> cells(int side) {
            return cells(side, FENCE_GAP);
        }

        /**
         * Клетки модулей при отступе наполнителя {@code margin} от края двора.
         *
         * @param side   сторона двора в клетках
         * @param margin отступ от северного края и от боковой стены
         * @return северо-западный угол каждого модуля в клетках двора
         */
        public List<ModuleCell> cells(int side, int margin) {
            if (side < requiredSide(margin)) {
                throw new IllegalArgumentException("двор " + side + " уже построек ("
                        + requiredSide(margin) + ")");
            }
            int originX = westSide ? margin : side - margin - width();
            int originZ = margin;
            if (originX < margin) {
                throw new IllegalArgumentException("двор " + side + " уже построек ("
                        + requiredSide(margin) + ")");
            }
            int baseX = minGridX() * pitch();
            int baseZ = minGridZ() * pitch();
            List<ModuleCell> cells = new ArrayList<>(modules.size());
            for (Module module : modules) {
                cells.add(new ModuleCell(module,
                        originX + module.originX(pitch()) - baseX,
                        originZ + module.originZ(pitch()) - baseZ));
            }
            return List.copyOf(cells);
        }
    }

    /**
     * Модуль, поставленный в конкретную клетку двора.
     *
     * @param module модуль раскладки
     * @param x      северо-западная клетка по X
     * @param z      северо-западная клетка по Z
     */
    public record ModuleCell(Module module, int x, int z) {

        /** Центральная клетка модуля по X. */
        public int centerX() {
            return this.x + MODULE_WIDTH / 2;
        }

        /** Центральная клетка модуля по Z. */
        public int centerZ() {
            return this.z + MODULE_WIDTH / 2;
        }
    }

    /**
     * Плац под палатки: {@link CampTentBlock#WIDTH}×{@link CampTentBlock#HEIGHT}
     * клеток под рядом построек.
     *
     * <p>Плац прижат к той же стене, что и застройка: у палаток остаётся
     * проход до забора, а костёр и постройки не задеты. Строка — первая после
     * прохода перед дверями, чтобы палатки не встали вплотную к входу.
     *
     * @param placed клетки модулей в координатах двора
     * @param west   сторона ряда модулей: запад или восток
     * @param gap    отступ до забора в клетках
     * @return прямоугольник плаца в координатах двора
     */
    public static CampShape.Rect tentPlaza(List<ModuleCell> placed, boolean west, int gap) {
        int bandMinX = Integer.MAX_VALUE;
        int bandMaxX = Integer.MIN_VALUE;
        for (ModuleCell cell : placed) {
            bandMinX = Math.min(bandMinX, cell.x());
            bandMaxX = Math.max(bandMaxX, cell.x() + MODULE_WIDTH - 1);
        }
        int x = west ? bandMinX : bandMaxX - CampTentBlock.WIDTH + 1;
        int z = gap + MODULE_WIDTH + 1;
        return new CampShape.Rect(x, z, CampTentBlock.WIDTH, CampTentBlock.HEIGHT);
    }

    /**
     * Двор по застройке: прямоугольники модулей, площадка костра и перемычка.
     *
     * <p>Забор обводит застройку, а не наоборот, поэтому двор — не квадрат
     * стороны {@code 2*radius+1}, а множество клеток: модули стоят полосой у
     * северного края, костёр — в центре, между ними перемычка шириной в три
     * клетки. Всё это раздувается на {@code gap} — это и есть проход от
     * построек до забора. Форма выходит ступенчатой: у полосы модулей и у
     * площадки костра разные края, поэтому обвод длиннее квадратного.
     *
     * @param cells  клетки модулей в координатах двора (см. {@link Layout#cells})
     * @param radius половина стороны площадки, в клетках; костёр стоит в центре
     * @param gap    проход от построек и костра до забора, в клетках
     * @return связная форма двора
     */
    public static CampShape courtyard(List<ModuleCell> cells, int radius, int gap) {
        return courtyard(cells, radius, gap, CampShape.Side.EAST);
    }

    /**
     * Двор с карманом под вышку и площадкой под дерево.
     *
     * <p>Тело вышки — квадрат 5×5, врезанный в забор внутрь двора, а вокруг
     * костра остаётся только кольцо в зазор. Поэтому двор выступает на четыре
     * клетки в сторону {@code towerSide}: карман равен габариту вышки, и она
     * занимает его целиком, а не встаёт в угол площадки.
     *
     * @param towerSide сторона, с которой режется карман под вышку
     */
    public static CampShape courtyard(List<ModuleCell> cells, int radius, int gap,
                                      CampShape.Side towerSide) {
        return courtyard(cells, radius, gap, towerSide, null);
    }

    /**
     * Двор с плацем под палатки.
     *
     * <p>Плац — отдельный прямоугольник двора, куда не заходят ни модули, ни
     * костёр: в нём встаёт проулок палаток ({@link CampTentBlock}). Без него
     * обвод обнимает только застройку, и пяти палаткам негде стоять.
     *
     * @param plaza плац в клетках двора до зазора или {@code null}
     */
    public static CampShape courtyard(List<ModuleCell> cells, int radius, int gap,
                                      CampShape.Side towerSide, CampShape.Rect plaza) {
        return courtyard(cells, radius, gap, towerSide, plaza, true);
    }

    /**
     * Двор с плацем и, по желанию, площадкой под дерево.
     *
     * <p>Дерево — необязательный модуль: оно украшает двор, но занимает
     * пять на пять клеток у южной стены, поэтому выпадает не в каждом лагере.
     * Решение принимает планировщик от сида, а здесь оно только применяется:
     * форма либо получает площадку, либо остаётся без неё.
     *
     * @param tree     вырезать ли площадку под дерево
     */
    public static CampShape courtyard(List<ModuleCell> cells, int radius, int gap,
                                      CampShape.Side towerSide, CampShape.Rect plaza,
                                      boolean tree) {
        if (cells.isEmpty()) {
            throw new IllegalArgumentException("двор без модулей");
        }
        if (gap < 0) {
            throw new IllegalArgumentException("зазор не может быть отрицательным: " + gap);
        }
        List<CampShape.Rect> rects = new ArrayList<>(cells.size() + 3);
        int bandMinX = Integer.MAX_VALUE;
        int bandMaxX = Integer.MIN_VALUE;
        int bandMinZ = Integer.MAX_VALUE;
        int bandMaxZ = Integer.MIN_VALUE;
        for (ModuleCell cell : cells) {
            rects.add(new CampShape.Rect(cell.x(), cell.z(), MODULE_WIDTH, MODULE_WIDTH));
            bandMinX = Math.min(bandMinX, cell.x());
            bandMaxX = Math.max(bandMaxX, cell.x() + MODULE_WIDTH - 1);
            bandMinZ = Math.min(bandMinZ, cell.z());
            bandMaxZ = Math.max(bandMaxZ, cell.z() + MODULE_WIDTH - 1);
        }
        int fireMinX = radius - CAMPFIRE_HALF;
        int fireMaxX = radius + CAMPFIRE_HALF;
        int fireMinZ = radius - CAMPFIRE_HALF;
        int fireMaxZ = radius + CAMPFIRE_HALF;
        // Проход перед дверями построек. Без него южный край полосы после
        // зазора оказывается линией забора: столбы встают прямо перед входом
        // фермы, и дорожка от ворот упирается в стену.
        rects.add(new CampShape.Rect(bandMinX, bandMaxZ + 1,
                bandMaxX - bandMinX + 1, 1));
        rects.add(new CampShape.Rect(fireMinX, fireMinZ, CAMPFIRE_SIZE, CAMPFIRE_SIZE));
        // Перемычка от полосы построек к площадке костра. Рукав идёт от южного
        // края полосы вниз и всегда доходит до клеток костра: раньше он
        // упирался в край полосы, двор распадался на два пятна, а забор тянул
        // между ними тупик из столбов и проволоки.
        if (bandMaxZ + 1 < fireMinZ) {
            int linkMinX;
            if (bandMaxX < fireMinX) {
                linkMinX = bandMaxX - LINK_WIDTH + 1;
            } else if (bandMinX > fireMaxX) {
                linkMinX = bandMinX;
            } else {
                linkMinX = Math.max(bandMinX, Math.min(fireMinX, bandMaxX - LINK_WIDTH + 1));
            }
            int linkMaxX = linkMinX + LINK_WIDTH - 1;
            rects.add(new CampShape.Rect(linkMinX, bandMaxZ + 1,
                    LINK_WIDTH, fireMinZ + 4 - bandMaxZ));
            // Костёр стоит сбоку от полосы — рукав подводится к нему по строке,
            // иначе он обрывался бы, не дойдя до площадки.
            if (linkMaxX < fireMinX) {
                rects.add(new CampShape.Rect(linkMaxX, fireMinZ + 2,
                        fireMinX - linkMaxX, LINK_WIDTH));
            } else if (linkMinX > fireMaxX) {
                rects.add(new CampShape.Rect(fireMaxX + 1, fireMinZ + 2,
                        linkMinX - fireMaxX - 1, LINK_WIDTH));
            }
        }
        if (plaza != null) {
            // Плац доводится до южного края площадки костра. Плац и костёр
            // режутся разными прямоугольниками, и разница в одну клетку по
            // низу давала ступеньку в южной стене: забор заходил на клетку
            // внутрь и сразу возвращался, а на поворотах вставали две опоры
            // через клетку. Ровнять низ дешевле, чем объяснять эту ступеньку.
            rects.add(new CampShape.Rect(plaza.x(), plaza.z(), plaza.width(),
                    Math.max(plaza.depth(), fireMaxZ - plaza.z() + 1)));
        }
        // Карман и площадка под дерево режутся уже по раздутой форме: зазор
        // нужен проходу между постройками и забором, а не самим площадкам.
        // Иначе карман вырастает на две клетки с каждой стороны, вышка встаёт
        // в его угол, а по краям остаются огрызки обвода.
        CampShape base = CampShape.of(rects).withGap(gap).withHolesFilled();
        if (towerSide == null) {
            return base;
        }
        CampShape shape = base.withRect(pocketRect(base, towerSide));
        if (plaza == null || !tree) {
            // Без плаца палаток нет и площадке под дерево не от чего
            // отсчитываться: она ставится планировщиком, который плац знает.
            return shape;
        }
        return shape.withRect(treePlot(shape, towerSide, plaza.z()));
    }

    /**
     * Карман под вышку: квадрат {@value #POCKET_SIZE}×{@value #POCKET_SIZE} в
     * южном углу двора.
     *
     * <p>Карман прижат к южному краю двора, чтобы его южная грань была
     * продолжением южной стены: тогда на юго-восточном углу нет ступени, а
     * нога вышки стоит в углу обвода. Внутренняя грань кармана совпадает с
     * боковым краем двора — тело вышки начинается прямо от него, и дверь
     * выходит во двор, а не в стену.
     *
     * <p>Форма передаётся ДО кармана: метод не идемпотентен, повторный вызов
     * на готовой форме сдвинул бы карман ещё на четыре клетки наружу.
     *
     * @param shape форма двора без кармана
     * @param side  сторона, с которой режется карман
     * @return прямоугольник кармана в клетках двора
     */
    public static CampShape.Rect pocketRect(CampShape shape, CampShape.Side side) {
        int z = shape.maxZ() - POCKET_SIZE + 1;
        int edge = innerEdge(shape, side, z, shape.maxZ());
        int x = side == CampShape.Side.WEST ? edge - POCKET_SIZE + 1 : edge;
        return new CampShape.Rect(x, z, POCKET_SIZE, POCKET_SIZE);
    }

    /**
     * Внутренний край двора на стороне {@code side} в полосе строк.
     *
     * <p>Берётся самая глубокая клетка полосы, а не габарит всей формы: у
     * ступенчатого двора боковой край на разных строках разный, и карман,
     * отсчитанный от общего габарита, отрывается от двора на клетку. Тогда
     * вышка стоит в стороне от забора, а между ними остаётся щель.
     */
    private static int innerEdge(CampShape shape, CampShape.Side side, int zFrom, int zTo) {
        boolean west = side == CampShape.Side.WEST;
        int edge = west ? Integer.MIN_VALUE : Integer.MAX_VALUE;
        for (int z = zFrom; z <= zTo; z++) {
            int rowEdge = west ? Integer.MAX_VALUE : Integer.MIN_VALUE;
            for (int x = shape.minX(); x <= shape.maxX(); x++) {
                if (!shape.contains(x, z)) {
                    continue;
                }
                rowEdge = west ? Math.min(rowEdge, x) : Math.max(rowEdge, x);
            }
            if (rowEdge == (west ? Integer.MAX_VALUE : Integer.MIN_VALUE)) {
                continue;
            }
            edge = west ? Math.max(edge, rowEdge) : Math.min(edge, rowEdge);
        }
        return edge;
    }

    /**
     * Площадка под дерево: квадрат {@value #TREE_PLOT_SIZE}×{@value #TREE_PLOT_SIZE}
     * в южном углу, противоположном вышке.
     *
     * <p>Дерево — такой же модуль лагеря, как мастерская или ферма, только
     * вместо стен у него крона: {@value #TREE_PLOT_SIZE} на {@value #TREE_PLOT_SIZE}
     * клеток, ствол по центру. Породу выбирает биом на генерации, поэтому
     * площадка одна на все биомы.
     *
     * <p>Сторона 7, а не 5: крона обычного саженца занимает 5×5, и на площадке
     * 5×5 она упиралась в сам обвод — панели забора стирали крайние листья.
     * Здесь ствол стоит в центре, крона доходит до второй клетки от края, и
     * между листвой и панелями остаётся свободная клетка.
     *
     * <p>Угол выбран так, чтобы крона не наезжала на вышку и на палатки:
     * площадка прижата к боку, противоположному карману, и начинается сразу за
     * последней строкой проулка палаток. Южнее палаток двор кончается, поэтому
     * площадка выступает за обвод — сад читается отдельным закутком, а не
     * клумбой посреди двора.
     *
     * @param shape       форма двора (с карманом или без)
     * @param towerSide   сторона, с которой стоит вышка
     * @param tentOriginZ первая строка проулка палаток
     * @return прямоугольник площадки в клетках двора
     */
    public static CampShape.Rect treePlot(CampShape shape, CampShape.Side towerSide,
                                          int tentOriginZ) {
        CampShape.Side side = towerSide == CampShape.Side.WEST
                ? CampShape.Side.EAST : CampShape.Side.WEST;
        int x = side == CampShape.Side.WEST
                ? shape.minX() : shape.maxX() - TREE_PLOT_SIZE + 1;
        return new CampShape.Rect(x, tentOriginZ + CampTentBlock.HEIGHT,
                TREE_PLOT_SIZE, TREE_PLOT_SIZE);
    }

    /**
     * Собрать лагерь по сиду.
     *
     * <p>Мастерская — одна комната у северного края двора. Сбоку к её ряду
     * добавляется пара «склад + ферма» — два модуля вплотную, входами на юг,
     * в свободный двор. Вышка клетки сетки не занимает: её место выбирается
     * по свободному участку стены (см. {@code CampWatchtowerLayout}). Сторона
     * двора, к которой прижата застройка, тоже выбирается сидом.
     *
     * @param seed сид лагеря (обычно от позиции)
     * @return раскладка, у которой {@link Layout#isConnected()} истинно
     */
    public static Layout compose(long seed) {
        Random random = new Random(seed);
        List<Module> modules = new ArrayList<>();
        // Мастерская одна: вторая-третья комната давала бы столько же наборов
        // верстаков, а пустые навесы без них смотрелись провалом.
        modules.add(new Module(Kind.WORKSHOP, 0, 0));
        // Пара «склад + ферма» стоит вплотную, в южном ряду застройки: так у
        // обоих входов с юга остаётся свободная строка двора, а дорожка от
        // ворот идёт по ней и не режет комнаты. Якорь — крайняя комната этого
        // ряда, поэтому пара пристраивается сбоку, а не к середине.
        // Сторона двора — из перемешанного числа, а не из nextBoolean: у
        // свежего Random на соседних сидах старший бит первого вызова
        // постоянен, и сторона не менялась бы.
        boolean westSide = random.nextInt(6) % 2 == 0;
        // Зазор между соседними модулями: 0 — общая опора, 1 — свободная клетка.
        int gap = random.nextInt(2);
        Module anchor = modules.get(0);
        for (Module module : modules) {
            boolean furtherX = westSide ? module.gridX() < anchor.gridX() : module.gridX() > anchor.gridX();
            boolean sameButLower = module.gridX() == anchor.gridX() && module.gridZ() > anchor.gridZ();
            if (furtherX || sameButLower) {
                anchor = module;
            }
        }
        int pairStep = westSide ? -1 : 1;
        // Склад-ангар пристраивается к мастерской с другой стороны, чем пара
        // «склад + ферма»: у мастерской два входа с юга, и склад закрывает
        // один из них своей стеной.
        modules.add(new Module(Kind.WAREHOUSE, -pairStep, 0));
        modules.add(new Module(Kind.STORAGE, anchor.gridX() + pairStep, anchor.gridZ()));
        modules.add(new Module(Kind.FARM, anchor.gridX() + 2 * pairStep, anchor.gridZ()));
        return new Layout(modules, westSide, gap);
    }
}
