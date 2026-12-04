package com.phian404.survivalpoints.camp.layout;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Раскладка модулей лагеря на сетке.
 *
 * <p>Только арифметика в клетках: ни блоков, ни уровня, ни шаблонов. Модуль
 * занимает {@link #MODULE_WIDTH} клеток и стоит на сетке с шагом
 * {@link #PITCH}: соседние модули делят клетку опоры, поэтому стык между
 * ними всегда собран из тех же опор, что и забор.
 *
 * <p>Состав лагеря выбирается сидом позиции лагеря, поэтому один и тот же
 * лагерь при повторной генерации собирается тем же.
 */
public final class CampModuleGrid {

    /** Ширина модуля в клетках: 4k+1, опоры по углам. */
    public static final int MODULE_WIDTH = 5;

    /** Шаг сетки: модуль минус общая опора, через которую стыкуются соседи. */
    public static final int PITCH = MODULE_WIDTH - 1;

    /** Отступ от построек до забора в клетках. */
    public static final int FENCE_GAP = 1;

    private CampModuleGrid() {
    }

    /**
     * Что стоит в модуле.
     *
     * <p>{@code TOWER} — вышка: она выше прочих модулей, но занимает ту же
     * клетку сетки, что и комната.
     */
    public enum Kind {
        WORKSHOP,
        STORAGE,
        FARM,
        TOWER
    }

    /**
     * Модуль на сетке.
     *
     * @param kind     содержимое
     * @param gridX    колонка сетки
     * @param gridZ    строка сетки
     * @param mirrored зеркальный вариант (склад слева или справа)
     */
    public record Module(Kind kind, int gridX, int gridZ, boolean mirrored) {

        /** Локальная клетка северо-западного угла модуля по X. */
        public int originX() {
            return gridX * PITCH;
        }

        /** Локальная клетка северо-западного угла модуля по Z. */
        public int originZ() {
            return gridZ * PITCH;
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
     */
    public record Layout(List<Module> modules, boolean westSide) {

        public Layout {
            modules = List.copyOf(modules);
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
            return MODULE_WIDTH + PITCH * (maxGridX() - minGridX());
        }

        /** Габарит построек по Z в клетках. */
        public int depth() {
            return MODULE_WIDTH + PITCH * (maxGridZ() - minGridZ());
        }

        /**
         * Минимальная сторона двора: габарит плюс отступ до забора, округлённый
         * вверх до чётного — сторона периметра всегда чётная.
         */
        public int requiredSide() {
            int raw = Math.max(width(), depth()) + FENCE_GAP * 2;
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
        public int requiredRadius(int requested) {
            return Math.max(requested, (requiredSide() + 1) / 2);
        }

        /**
         * Клетки модулей в координатах двора.
         *
         * <p>Застройка прижата к северному краю двора и к одной из боковых
         * сторон, а не стоит по центру: перед воротами остаётся свободный
         * плац, а вход не упирается в стену первого же модуля. От забора
         * постройки отделяет {@link CampModuleGrid#FENCE_GAP}. Смещение
         * считается от минимальной колонки сетки, поэтому отрицательные
         * индексы (вышка к северу от комнаты) не уводят раскладку за край.
         *
         * @param side сторона двора в клетках (чётная, не меньше
         *             {@link #requiredSide()})
         * @return северо-западный угол каждого модуля в клетках двора
         */
        public List<ModuleCell> cells(int side) {
            if (side < requiredSide()) {
                throw new IllegalArgumentException("двор " + side + " уже построек ("
                        + requiredSide() + ")");
            }
            int originX = westSide ? FENCE_GAP : side - 1 - width();
            int originZ = FENCE_GAP;
            if (originX < FENCE_GAP) {
                throw new IllegalArgumentException("двор " + side + " уже построек ("
                        + requiredSide() + ")");
            }
            int baseX = minGridX() * PITCH;
            int baseZ = minGridZ() * PITCH;
            List<ModuleCell> cells = new ArrayList<>(modules.size());
            for (Module module : modules) {
                cells.add(new ModuleCell(module,
                        originX + module.originX() - baseX,
                        originZ + module.originZ() - baseZ));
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
     * Собрать лагерь по сиду.
     *
     * <p>Основа — цепочка комнат: одна, две встык или три буквой Г.
     * Сбоку к южному ряду добавляется пара «склад (возможно зеркальный) +
     * ферма» — два модуля вплотную, входами на юг, в свободный двор, —
     * а иногда ещё и вышка с северного края. Сторона двора, к которой
     * прижата застройка, тоже выбирается сидом.
     *
     * @param seed сид лагеря (обычно от позиции)
     * @return раскладка, у которой {@link Layout#isConnected()} истинно
     */
    public static Layout compose(long seed) {
        Random random = new Random(seed);
        int rooms = 1 + random.nextInt(3);
        List<Module> modules = new ArrayList<>();
        int gridX = 0;
        int gridZ = 0;
        // Три комнаты идут буквой Г, и первый шаг всегда по Z: угловой шаблон
        // мастерской — это Г, у которой свободна северо-восточная четверть.
        // При обратном порядке шаблон лёг бы только с поворотом на 180°, и
        // верстаки встали бы к северной стене вместо двора.
        boolean alongX = rooms < 3 && random.nextBoolean();
        for (int i = 0; i < rooms; i++) {
            modules.add(new Module(Kind.WORKSHOP, gridX, gridZ, false));
            if (i + 1 < rooms) {
                if (alongX) {
                    gridX++;
                } else {
                    gridZ++;
                }
                alongX = !alongX;
            }
        }
        // Пара «склад + ферма» стоит вплотную, в южном ряду застройки: так у
        // обоих входов с юга остаётся свободная строка двора, а дорожка от
        // ворот идёт по ней и не режет комнаты. Якорь — крайняя комната этого
        // ряда, поэтому пара пристраивается сбоку, а не к середине.
        boolean westSide = random.nextBoolean();
        Module anchor = modules.get(0);
        for (Module module : modules) {
            boolean furtherX = westSide ? module.gridX() < anchor.gridX() : module.gridX() > anchor.gridX();
            boolean sameButLower = module.gridX() == anchor.gridX() && module.gridZ() > anchor.gridZ();
            if (furtherX || sameButLower) {
                anchor = module;
            }
        }
        int pairStep = westSide ? -1 : 1;
        boolean storageMirrored = random.nextBoolean();
        modules.add(new Module(Kind.STORAGE, anchor.gridX() + pairStep, anchor.gridZ(), storageMirrored));
        modules.add(new Module(Kind.FARM, anchor.gridX() + 2 * pairStep, anchor.gridZ(), false));
        if (random.nextBoolean()) {
            Module first = modules.get(0);
            modules.add(new Module(Kind.TOWER, first.gridX(), first.gridZ() - 1, false));
        }
        return new Layout(modules, westSide);
    }
}
