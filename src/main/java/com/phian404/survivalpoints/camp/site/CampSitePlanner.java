package com.phian404.survivalpoints.camp.site;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.CampTuning;
import com.phian404.survivalpoints.camp.gen.CampGenerator;
import com.phian404.survivalpoints.camp.layout.CampModuleGrid;
import com.phian404.survivalpoints.camp.layout.CampPerimeterLayout;
import com.phian404.survivalpoints.camp.layout.CampShape;
import com.phian404.survivalpoints.camp.layout.CampSpanLayout;
import com.phian404.survivalpoints.camp.layout.CampTentBlock;
import com.phian404.survivalpoints.camp.layout.CampWallPlan;
import com.phian404.survivalpoints.camp.layout.CampWatchtowerLayout;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSavedData;
import com.phian404.survivalpoints.camp.terrain.CampTerrainEditor;
import com.phian404.survivalpoints.camp.terrain.CampTerrainProbe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * План лагеря и оценка участка.
 *
 * <p>Порядок создания лагеря: сначала рассчитать план и проверить участок, и
 * только при успехе писать {@link CampRecord} в {@link CampSavedData} и ставить
 * блоки. Обратный порядок (создать запись, потом пытаться строить) оставляет в
 * мире лагерь-призрак: запись есть, блоков нет, а слоты указывают в воздух.
 * Поэтому все причины отказа известны до записи.
 *
 * <p>Здесь живёт оценка площадки: перепад высот, вода и лава, поиск лучшего
 * центра из сетки кандидатов и выбор стороны ворот. Готовые проверки «можно ли
 * строить» — в {@link CampSiteChecks}, чтение рельефа — в
 * {@link CampTerrainProbe}, правка блоков — в {@link CampTerrainEditor}.
 *
 * <p>Высота клетки — первый воздушный блок над настоящим грунтом
 * ({@code surfaceAirY = groundBlockY + 1}). Стволы, листва и заменяемая
 * растительность при съёме высот пропускаются, поэтому перепад считается по
 * рельефу, а не по деревьям. Пол двора — медиана этих высот: выравнивание и
 * подсыпает низины, и срезает бугры, поэтому ярус выбирается по середине.
 *
 * <p>План — данные, а не блоки: {@link CampGenerator} использует его как
 * единственный источник решений «где ворота», «куда смотрят слоты»,
 * «на каком ярусе пол». Это исключает расхождение между проверкой участка и
 * фактической застройкой.
 */
public final class CampSitePlanner {

    /**
     * Сторона шаблона фермы, с которой у неё вход.
     *
     * <p>В {@code farm_lvl1}/{@code farm_lvl2} дорожка {@code dirt_path} лежит
     * в северном ряду ({@code z = 0}), грядки — южнее. Ферма стоит южнее
     * склада, их общий ряд опор — северная стена модуля, поэтому вход
     * разворачивается на юг: он должен смотреть наружу двора, а не в склад.
     */
    private static final Direction FARM_ENTRANCE = Direction.NORTH;
    /** Вход {@code storage_lvl1} — южная сторона шаблона. */
    private static final Direction STORAGE_ENTRANCE = Direction.SOUTH;
    /**
     * Вход {@code warehouse_lvl1} — северная сторона шаблона.
     *
     * <p>Склад-ангар вырезан из угловой заготовки: бочки, печь и верстак
     * стоят у южной стены, открытая сторона смотрит на север. Во двор он
     * разворачивается открытой стороной, как и остальные модули.
     */
    private static final Direction WAREHOUSE_ENTRANCE = Direction.NORTH;

    /**
     * Сторона шаблона мастерской, с которой у неё вход.
     *
     * <p>В {@code workshop_lvl1} пол из {@code dirt_path} тянется к северному
     * ряду ({@code z = 0}), верстаки TaCZ стоят в южном ({@code z = 4}).
     * Входом считается сторона дорожки, поэтому модуль разворачивается на 180°
     * от планировки: иначе вход смотрит в забор, а верстаки — в калитку.
     */
    private static final Direction WORKSHOP_ENTRANCE = Direction.NORTH;

    /**
     * Сторона шаблона вышки, на которой стоит лестница.
     *
     * <p>Вышка поворачивается этой стороной к костру, поэтому лестница всегда
     * оказывается со стороны двора, на какой бы стене лагеря вышка ни встала.
     * В {@code watchtower.nbt} колонка лестницы — в западной половине квадрата.
     */
    private static final Direction WATCHTOWER_LADDER_SIDE = Direction.WEST;

    /**
     * Ширина габарита вышки по X и Z (шаблон {@code 5×8×5}).
     *
     * <p>Вышка занимает угловой квадрат периметра: её стены продолжают стены
     * лагеря, поэтому периметр пропускает эти клетки и примыкает к угловым
     * опорам модуля. Число задано в {@link CampPerimeterLayout}, чтобы
     * планировщик и раскладка периметра пользовались одним значением.
     */
    public static final int WATCHTOWER_FOOTPRINT = CampWatchtowerLayout.FOOTPRINT;

    /**
     * Ширина коридора подхода к воротам в блоках.
     *
     * <p>3 блока: клетка проёма и по одной соседней слева и справа. Одно
     * значение для оценки ориентации и для правки рельефа — иначе оценка и
     * генерация описывали бы разные коридоры.
     */
    public static final int APPROACH_WIDTH = 3;

    /**
     * Перепад, который игрок переступает без правки рельефа (в блоках).
     *
     * <p>Один блок — обычная ступенька. Клетка с большим перепадом требует
     * среза или подсыпки, поэтому считается неудобной для подхода.
     */
    public static final int APPROACH_STEP_LIMIT = 1;

    /**
     * Порядок перебора ориентаций лагеря.
     *
     * <p>Первым идёт юг: на ровной площадке все стороны равноценны, и
     * прежнее поведение (ворота на юге) сохраняется. Далее — по часовой
     * стрелке, чтобы порядок был предсказуемым и не зависел от реализации.
     */
    private static final Direction[] ORIENTATIONS = {
            Direction.SOUTH, Direction.WEST, Direction.NORTH, Direction.EAST};

    private CampSitePlanner() {
    }

    /**
     * План застройки лагеря.
     *
     * <p>{@link #getRequestPos()} — исходная точка запроса, а центр площадки,
     * ярус пола и позиция радио-якоря — независимые результаты планирования.
     * Кандидат один: центр прежний, а пол выбран по медиане высот площадки.
     * Генератор не должен выводить геометрию или высоту из точки запроса.
     *
     * <p>Все позиции хранятся в мировых координатах, но рассчитаны в
     * <b>локальной сетке</b> периметра: клетки {@code 0..2*radius} по X и Z,
     * где {@code 0} — северо-западный угол, {@code 2*radius} — юго-восточный.
     * Планировка описана один раз для локального юга и переносится в мир
     * поворотом {@link #getLayoutRotation()}, поэтому геометрия не зависит от
     * того, куда в мире смотрят ворота.
     *
     * <p>Повороты модулей отдельные: у шаблонов разные стороны входа
     * (см. константы {@code *_ENTRANCE}), и общий угол разворота всех
     * модулей сразу поставил бы вход одной из построек к забору.
     */
    public static final class Plan {

        private final BlockPos requestPos;
        private final BlockPos center;
        private final int radius;
        private final int gateLocalX;
        private final int gateLocalZ;
        private final int floorY;
        private final int medianY;
        private final Rotation layoutRotation;
        private final Rotation watchtowerRotation;
        private final Rotation farmRotation;
        private final Rotation storageRotation;
        private final Rotation warehouseRotation;
        private final Rotation workshopRotation;
        private final BlockPos gatePos;
        private final BlockPos watchtowerPos;
        private final BlockPos farmPos;
        private final BlockPos storagePos;
        private final BlockPos warehousePos;
        private final CampWatchtowerLayout watchtower;
        private final int[] surfaceAirY;
        private final BlockState[] surfaceStates;
        private final CampSpanLayout.Spans spans;
        private final CampModuleGrid.Layout layout;
        private final CampShape shape;
        private final CampShape worldShape;
        private final CampWallPlan wall;
        private final int tentOriginX;
        private final int tentOriginZ;
        private final boolean treeModule;

        private Plan(BlockPos requestPos, BlockPos center, int radius, int gateLocalX, int gateLocalZ,
                     int floorY, int medianY,
                     Rotation layoutRotation, Rotation watchtowerRotation, Rotation farmRotation,
                     Rotation storageRotation, Rotation warehouseRotation, Rotation workshopRotation,
                     BlockPos gatePos,
                     BlockPos watchtowerPos,
                     BlockPos farmPos, BlockPos storagePos, BlockPos warehousePos,
                     CampWatchtowerLayout watchtower,
                     int[] surfaceAirY, BlockState[] surfaceStates,
                     CampSpanLayout.Spans spans, CampModuleGrid.Layout layout,
                     CampShape shape, CampShape worldShape, CampWallPlan wall,
                     int tentOriginX, int tentOriginZ, boolean treeModule) {
            this.requestPos = requestPos;
            this.center = center;
            this.radius = radius;
            this.gateLocalX = gateLocalX;
            this.gateLocalZ = gateLocalZ;
            this.floorY = floorY;
            this.medianY = medianY;
            this.layoutRotation = layoutRotation;
            this.watchtowerRotation = watchtowerRotation;
            this.farmRotation = farmRotation;
            this.storageRotation = storageRotation;
            this.warehouseRotation = warehouseRotation;
            this.workshopRotation = workshopRotation;
            this.gatePos = gatePos;
            this.watchtowerPos = watchtowerPos;
            this.farmPos = farmPos;
            this.storagePos = storagePos;
            this.warehousePos = warehousePos;
            this.watchtower = watchtower;
            this.surfaceAirY = surfaceAirY;
            this.surfaceStates = surfaceStates;
            this.spans = spans;
            this.layout = layout;
            this.shape = shape;
            this.worldShape = worldShape;
            this.wall = wall;
            this.tentOriginX = tentOriginX;
            this.tentOriginZ = tentOriginZ;
            this.treeModule = treeModule;
        }

        /**
         * Раскладка модулей лагеря на сетке.
         *
         * <p>Сторона двора выбрана не меньше {@link CampModuleGrid.Layout#requiredSide()},
         * поэтому постройки всегда помещаются с проходом до забора.
         */
        public CampModuleGrid.Layout getLayout() {
            return this.layout;
        }

        /**
         * Модули, поставленные в клетки двора.
         *
         * <p>Габарит раскладки центрируется во дворе: между постройкой и
         * забором остаётся не меньше {@link CampModuleGrid#FENCE_GAP} клеток.
         *
         * @return северо-западные углы модулей в локальных клетках
         */
        public List<CampModuleGrid.ModuleCell> getModules() {
            return this.layout.cells(getSide());
        }

        /**
         * Расстановка опор по стене: пролёты 3–5 панелей, рама ворот закреплена.
         *
         * <p>Сид берётся от центра площадки, поэтому один и тот же лагерь при
         * повторной генерации собирается с тем же рисунком стены.
         */
        public CampSpanLayout.Spans getSpans() {
            return this.spans;
        }

        /**
         * Форма двора в локальных клетках.
         *
         * <p>Двор собирается из застройки: полоса модулей у северного края,
         * площадка костра в центре и перемычка между ними, раздутые на зазор.
         * Забор идёт по обводу этой формы, поэтому у двора ступенчатые края,
         * а не квадрат {@code 2r+1}.
         */
        public CampShape getShape() {
            return this.shape;
        }

        /**
         * Форма двора в мировых координатах: клетки {@code 0..2*radius} от центра.
         *
         * <p>Запись лагеря хранит именно её: проверки двора и территории идут по
         * клеткам, поэтому поворот планировки в них уже учтён.
         */
        public CampShape getWorldShape() {
            return this.worldShape;
        }

        /**
         * Раскладка стены по обводу формы: опоры, панели, проволока и ворота.
         *
         * <p>Генератор ставит забор только по этой раскладке. Ворота закреплены
         * на южной клетке {@code (radius, 2*radius)}, пока форма квадратная.
         */
        public CampWallPlan getWall() {
            return this.wall;
        }

        /** Исходная точка запроса; не является центром площадки или якорем. */
        public BlockPos getRequestPos() {
            return this.requestPos;
        }

        /**
         * Центр лагеря — геометрический центр двора.
         *
         * <p>Здесь стоит костёр: он же точка развязки дорожек и якорь записи
         * лагеря. Отдельного блока-якоря в лагере нет.
         */
        public BlockPos getCenter() {
            return this.center;
        }

        public int getRadius() {
            return this.radius;
        }

        /**
         * Северо-западная клетка плаца под палатки.
         *
         * <p>Плац вырезан из двора в свободном углу: между рядом модулей и
         * костром, у западной или восточной стены. В нём стоит проулок
         * {@link CampTentBlock}; генератор не ищет место сам, иначе палатки
         * могли бы встать на дорожку или на костёр.
         */
        public int getTentOriginX() {
            return this.tentOriginX;
        }

        /** Северо-западная клетка плаца под палатки по Z. */
        public int getTentOriginZ() {
            return this.tentOriginZ;
        }

        /**
         * Есть ли в лагере площадка под дерево.
         *
         * <p>Дерево выпадает не в каждом лагере: площадка занимает пять на
         * пять клеток у южной стены, и в тесном дворе её просто некуда
         * вырезать. Признак считается от центра лагеря, поэтому повторная
         * генерация того же места даёт тот же ответ.
         */
        public boolean hasTreeModule() {
            return this.treeModule;
        }

        /** Сторона периметра в блоках ({@code 2*radius+1}). */
        public int getSide() {
            return this.radius * 2 + 1;
        }

        /**
         * Перевести локальную клетку сетки в мировую точку.
         *
         * <p>Смещение от центра поворачивается на {@link #getLayoutRotation()},
         * поэтому один и тот же расчёт планировки даёт ворота на любой из
         * четырёх сторон.
         *
         * @param localX клетка по X ({@code 0..2*radius}, {@code 0} — локальный запад)
         * @param localZ клетка по Z ({@code 0..2*radius}, {@code 0} — локальный север)
         * @param y      ярус в мире
         * @return мировая точка
         */
        public BlockPos localToWorld(int localX, int localZ, int y) {
            return worldFromLocal(this.center, this.radius, this.layoutRotation, localX, localZ, y);
        }

        /**
         * Ярус пола двора: первый воздушный блок над поверхностью.
         * На нём стоят посты, секции и модули.
         */
        public int getFloorY() {
            return this.floorY;
        }

        /**
         * Медиана высот клеток — выбранный ярус пола лагеря.
         *
         * <p>Значения карты — первые воздушные блоки над грунтом, поэтому
         * медиана уже использует конвенцию {@code floorY} и не требует
         * дополнительного смещения. Она равна {@link #getFloorY()}; оба поля
         * сохранены для статистики и последующих этапов оценки.
         */
        public int getMedianY() {
            return this.medianY;
        }

        /**
         * Поворот локальной сетки планировки.
         *
         * <p>Локальный юг (сторона ворот) после поворота смотрит в
         * {@link #getGateFacing()}. Один и тот же угол применяется к сетке,
         * к поворотам шаблонов модулей и к осям панелей периметра.
         */
        public Rotation getLayoutRotation() {
            return this.layoutRotation;
        }

        /** Мировое направление, в которое ворота смотрят наружу. */
        public Direction getGateFacing() {
            return this.layoutRotation.rotate(Direction.SOUTH);
        }

        /** Ось стены с воротами в мировых координатах. */
        public Direction.Axis getGateWallAxis() {
            return this.getGateFacing().getAxis() == Direction.Axis.Z
                    ? Direction.Axis.X : Direction.Axis.Z;
        }

        /**
         * Ось локальной сетки в мировых координатах.
         *
         * <p>Ось выводится из фактического поворота опорного направления:
         * поворот на 90° меняет оси местами, на 180° оставляет их прежними.
         * Нужен панелям и проволоке — их ось должна совпасть со стеной.
         *
         * @param localAxis ось в локальной сетке
         * @return та же ось после поворота планировки
         */
        public Direction.Axis worldAxis(Direction.Axis localAxis) {
            Direction anchor = localAxis == Direction.Axis.X ? Direction.EAST : Direction.SOUTH;
            return this.layoutRotation.rotate(anchor).getAxis();
        }

        /** Локальная клетка створки ворот по X. */
        public int getGateLocalX() {
            return this.gateLocalX;
        }

        /** Локальная строка ворот по Z — южный край обвода. */
        public int getGateLocalZ() {
            return this.gateLocalZ;
        }

        /** Локальная клетка костра по X — центр двора. */
        public int getCampfireLocalX() {
            return this.radius;
        }

        /** Локальная клетка костра по Z — центр двора. */
        public int getCampfireLocalZ() {
            return this.radius;
        }

        /**
         * Локальная клетка конца дорожки от ворот.
         *
         * <p>Дорожка подходит к южной клетке кольца вокруг костра: само
         * кольцо уже выложено тропинкой, поэтому последний шаг дорожки
         * смыкается с ним.
         */
        public int getHeartPathLocalZ() {
            return this.radius + 1;
        }

        /**
         * Локальная строка южной клетки кольца вокруг костра.
         *
         * <p>Отсюда начинается ветка к палаткам: сама клетка уже дорожка
         * кольца, поэтому ветку видно от костра, а не из его середины.
         */
        public int getCampfireSouthLocalZ() {
            return this.radius + CampModuleGrid.CAMPFIRE_HALF;
        }

        /** Локальная клетка центра фермы по X. */
        public int getFarmLocalX() {
            return farmCell().centerX();
        }

        /** Локальная клетка центра фермы по Z. */
        public int getFarmLocalZ() {
            return farmCell().centerZ();
        }

        private CampModuleGrid.ModuleCell farmCell() {
            return this.layout.cells(getSide()).stream()
                    .filter(cell -> cell.module().kind() == CampModuleGrid.Kind.FARM)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("в раскладке лагеря нет фермы"));
        }

        /**
         * Поворот вышки: вход шаблона смотрит во двор.
         *
         * <p>Вышка стоит в локальном юго-западном углу периметра, поэтому при
         * любом повороте планировки её северная и восточная открытые стороны
         * остаются обращёнными внутрь двора.
         */
        public Rotation getWatchtowerRotation() {
            return this.watchtowerRotation;
        }

        /** Поворот фермы: вход шаблона развёрнут во двор (на юг). */
        public Rotation getFarmRotation() {
            return this.farmRotation;
        }

        /**
         * Поворот мастерской: вход шаблона развёрнут во двор (на юг).
         *
         * <p>Комнаты стоят у северного края двора, а дорожка {@code workshop_lvl1}
         * лежит в северном ряду шаблона. Без доворота на 180° вход смотрел бы
         * в забор, а верстаки — в калитку.
         */
        public Rotation getWorkshopRotation() {
            return this.workshopRotation;
        }

        /**
         * Поворот склада: вход шаблона развёрнут во двор (на юг).
         *
         * <p>У {@code storage_lvl1} вход на южной стороне шаблона, поэтому
         * хватает поворота планировки — {@code farm_lvl1} приходится доворачивать
         * на 180°, у него вход на севере.
         */
        public Rotation getStorageRotation() {
            return this.storageRotation;
        }

        /** Позиция створки ворот (нижняя половина двери). */
        public BlockPos getGatePos() {
            return this.gatePos;
        }

        /** Точка размещения вышки (центр её габарита). */
        public BlockPos getWatchtowerPos() {
            return this.watchtowerPos;
        }

        /** Точка размещения фермы (центр её габарита). */
        public BlockPos getFarmPos() {
            return this.farmPos;
        }

        /** Точка размещения склада (центр его габарита). */
        public BlockPos getStoragePos() {
            return this.storagePos;
        }

        /** Точка размещения склада-ангара (центр его габарита). */
        public BlockPos getWarehousePos() {
            return this.warehousePos;
        }

        /** Поворот склада-ангара: открытая сторона развёрнута во двор. */
        public Rotation getWarehouseRotation() {
            return this.warehouseRotation;
        }

        /** Место вышки в линии забора. */
        public CampWatchtowerLayout getWatchtowerLayout() {
            return this.watchtower;
        }

        /**
         * Фактическая высота свободного блока над грунтом в клетке площадки.
         *
         * <p>Генератор выравнивает каждую клетку относительно
         * {@link #getFloorY()}: разница между этой высотой и полом двора —
         * столько блоков нужно подсыпать или срезать.
         *
         * @param localX клетка по X ({@code 0..2*radius})
         * @param localZ клетка по Z ({@code 0..2*radius})
         * @return первый воздушный ярус над грунтом этой клетки
         */
        public int cellSurfaceY(int localX, int localZ) {
            return this.surfaceAirY[sampleIndex(localX, localZ)];
        }

        /**
         * Блок, лежавший на поверхности клетки до выравнивания.
         *
         * <p>Сохраняется, чтобы вернуть на {@code floorY - 1} именно
         * {@code grass_block} или {@code sand}, а не голый {@code dirt}:
         * иначе выровненный двор выглядел бы искусственной насыпью.
         *
         * @param localX клетка по X ({@code 0..2*radius})
         * @param localZ клетка по Z ({@code 0..2*radius})
         * @return состояние поверхностного блока клетки
         */
        public BlockState cellSurfaceState(int localX, int localZ) {
            return this.surfaceStates[sampleIndex(localX, localZ)];
        }

        /**
         * Индекс карты высот для локальной клетки планировки.
         *
         * <p>Карта снята в мировых осях ещё до выбора ориентации, поэтому
         * локальное смещение клетки переводится в мировое тем же поворотом,
         * что и {@link #localToWorld}. Без этого после поворота планировки
         * высоты читались бы из чужих колонок.
         *
         * @param localX локальная клетка по X
         * @param localZ локальная клетка по Z
         * @return индекс в {@link #surfaceAirY} и {@link #surfaceStates}
         */
        private int sampleIndex(int localX, int localZ) {
            BlockPos world = localToWorld(localX, localZ, 0);
            int cells = getSide();
            return (world.getX() - this.center.getX() + this.radius) * cells
                    + (world.getZ() - this.center.getZ() + this.radius);
        }
    }

    /**
     * Режим поиска площадки.
     *
     * <p>{@link #BEST_EFFORT} — прежний ручной путь: незагруженные центры
     * пропускаются, выбирается лучший среди доступных.
     *
     * <p>{@link #STRICT} — автоматический путь: должны быть полноценно оценены
     * все {@link #SITE_SEARCH_MAX_CANDIDATES} центров. Если хотя бы один центр
     * оценить нельзя, возвращается {@link Outcome.Status#NOT_READY} — выбор
     * лучшего из неполного набора запрещён.
     */
    public enum SearchMode {
        BEST_EFFORT,
        STRICT
    }

    /**
     * Результат проверки: план, окончательный отказ или временная недоступность.
     */
    public static final class Outcome {

        public enum Status {
            PLAN,
            REJECTED,
            NOT_READY
        }

        private final Status status;
        private final Plan plan;
        private final String refusal;

        private Outcome(Status status, Plan plan, String refusal) {
            this.status = status;
            this.plan = plan;
            this.refusal = refusal;
        }

        public static Outcome success(Plan plan) {
            return new Outcome(Status.PLAN, plan, null);
        }

        public static Outcome rejected(String reason) {
            return new Outcome(Status.REJECTED, null, reason);
        }

        public static Outcome notReady(String reason) {
            return new Outcome(Status.NOT_READY, null, reason);
        }

        public Status status() {
            return this.status;
        }

        public boolean isSuccess() {
            return this.status == Status.PLAN;
        }

        @Nullable
        public Plan getPlan() {
            return this.plan;
        }

        @Nullable
        public String getRefusal() {
            return this.refusal;
        }
    }

    /**
     * Проверить участок и построить план.
     *
     * <p>Перебирается ограниченная сетка центров вокруг {@code requestPos}.
     * Для каждого центра проверяются рельеф, жидкости, пересечения, зона
     * подготовки и четыре ориентации. Все чтения идут по уже загруженным
     * чанкам: поиск не вызывает генерацию и не меняет мир. После выбора
     * {@link CampManager} выполняет подготовку и перенос радио.
     *
     * @param level      серверный уровень
     * @param requestPos исходная точка запроса (где игрок поставил радио)
     * @param radius     радиус лагеря
     * @return план или причина отказа
     */
    public static Outcome plan(ServerLevel level, BlockPos requestPos, int radius) {
        return plan(level, new CampSiteRequest(
                CampSiteRequest.Source.MANUAL_RADIO, requestPos, radius), SearchMode.BEST_EFFORT);
    }

    /**
     * Проверить участок и построить план с заданным источником и режимом.
     *
     * <p>{@link SearchMode#BEST_EFFORT} сохраняет прежнее поведение: незагруженные
     * центры пропускаются, выбирается лучший среди доступных.
     *
     * <p>{@link SearchMode#STRICT} требует полноценной оценки всех
     * {@link #SITE_SEARCH_MAX_CANDIDATES} центров. Если какой-то центр нельзя
     * оценить (чанки не готовы) или оценка дала временную недоступность
     * (незагруженная ссылка на структуру), возвращается
     * {@link Outcome.Status#NOT_READY}. Выбор лучшего из неполного набора
     * запрещён.
     *
     * @param level   серверный уровень
     * @param request источник запроса (ручное радио или автоматическая ячейка)
     * @param mode    режим поиска
     * @return план, окончательный отказ или временная недоступность
     */
    public static Outcome plan(ServerLevel level, CampSiteRequest request, SearchMode mode) {
        BlockPos requestPos = request.requestPos();
        CampModuleGrid.Layout layout = CampModuleGrid.compose(requestPos.asLong());
        // Зазор до забора включается вместе с обводом по застройке. Радиус
        // держим не меньше аванпоста с плацем: в двор меньше 25 клеток проулок
        // палаток уже не встаёт между костром и стеной.
        int gap = CampModuleGrid.FENCE_GAP;
        int radius = layout.requiredRadius(
                Math.max(request.radius(), CampTuning.compactRadius(requestPos.asLong())), gap);
        boolean strict = mode == SearchMode.STRICT;

        SiteScore best = null;
        String lastRefusal = null;
        String notReadyReason = null;
        int checked = 0;

        for (BlockPos center : CampSiteSearch.candidateCenters(requestPos)) {
            if (checked >= CampSiteSearch.SITE_SEARCH_MAX_CANDIDATES) {
                break;
            }
            if (!CampSiteSearch.isAreaReady(level, center, radius, strict)) {
                if (strict) {
                    notReadyReason = "Чанки центра " + center.getX() + "," + center.getZ()
                            + " ещё не готовы";
                    break;
                }
                continue;
            }
            checked++;

            SiteCandidate candidate = evaluateSite(level, request, center, radius, gap, layout);
            if (candidate.notReady) {
                if (strict) {
                    notReadyReason = candidate.refusal;
                    break;
                }
                continue;
            }
            if (candidate.plan != null) {
                SiteScore score = new SiteScore(candidate.plan, candidate.orientation);
                if (best == null || score.isBetterThan(best)) {
                    best = score;
                }
            } else if (lastRefusal == null) {
                lastRefusal = candidate.refusal;
            }
        }

        if (strict) {
            if (notReadyReason != null) {
                return Outcome.notReady(notReadyReason);
            }
            if (checked < CampSiteSearch.SITE_SEARCH_MAX_CANDIDATES) {
                return Outcome.notReady("Оценено " + checked + " из "
                        + CampSiteSearch.SITE_SEARCH_MAX_CANDIDATES + " центров");
            }
        }

        if (best != null) {
            return Outcome.success(best.plan);
        }
        return Outcome.rejected(lastRefusal != null
                ? lastRefusal : "Подходящая площадка не найдена");
    }

    /**
     * Полностью оценить один центр: рельеф, высоту, ориентацию и зону подготовки.
     *
     * @param level      серверный уровень
     * @param requestPos исходная точка запроса
     * @param center     центр кандидата
     * @param radius     радиус лагеря
     * @return план либо причина отказа
     */
    private static SiteCandidate evaluateSite(ServerLevel level, CampSiteRequest request,
                                              BlockPos center, int radius, int gap,
                                              CampModuleGrid.Layout layout) {
        BlockPos requestPos = request.requestPos();
        boolean manualRadio = request.source() == CampSiteRequest.Source.MANUAL_RADIO;

        String conflict = CampSiteChecks.findCampConflict(level, center, radius);
        if (conflict != null) {
            return SiteCandidate.refused(conflict);
        }

        int half = radius;
        int minX = center.getX() - half;
        int minZ = center.getZ() - half;
        int cells = radius * 2 + 1;
        int[] surfaceAirY = new int[cells * cells];
        BlockState[] surfaceStates = new BlockState[cells * cells];
        int[] stats = new int[cells * cells];
        int statsCount = 0;

        for (int lx = 0; lx < cells; lx++) {
            for (int lz = 0; lz < cells; lz++) {
                int x = minX + lx;
                int z = minZ + lz;
                // Исключение колонки исходного радио — только для ручного пути.
                // AUTO_CELL не ставит радио в точке запроса, поэтому грунт
                // ищется во всех колонках без пропуска яруса.
                boolean isRequestColumn = manualRadio
                        && x == requestPos.getX() && z == requestPos.getZ();
                int groundY = isRequestColumn
                        ? CampTerrainProbe.findGroundY(level, x, z, requestPos.getY())
                        : CampTerrainProbe.findGroundY(level, x, z);
                if (groundY == CampTerrainProbe.FLUID_FOUND) {
                    groundY = CampTerrainProbe.resolvePuddleGroundY(level, x, z, requestPos,
                            isRequestColumn);
                    if (groundY == CampTerrainProbe.FLUID_FOUND) {
                        return SiteCandidate.refused("Вода или лава на площадке у " + x + "," + z);
                    }
                }
                if (groundY == CampTerrainProbe.NO_GROUND) {
                    return SiteCandidate.refused("Нет грунта на площадке у " + x + "," + z);
                }
                int cell = lx * cells + lz;
                surfaceAirY[cell] = groundY + 1;
                surfaceStates[cell] = level.getBlockState(new BlockPos(x, groundY, z));
                stats[statsCount++] = groundY + 1;
            }
        }

        int medianY = median(stats, statsCount);
        int floorY = medianY;
        int maxDeviation = 0;
        for (int i = 0; i < statsCount; i++) {
            maxDeviation = Math.max(maxDeviation, Math.abs(stats[i] - floorY));
        }
        if (maxDeviation > CampTuning.CAMP_MAX_HEIGHT_DELTA) {
            return SiteCandidate.refused("Слишком неровная площадка: отклонение от пола "
                    + maxDeviation + " блоков, допустимо " + CampTuning.CAMP_MAX_HEIGHT_DELTA
                    + " (медианный уровень участка " + medianY + ")");
        }

        CampSiteChecks.StructureCheck structureCheck =
                CampSiteChecks.findStructureConflict(level, center, radius, floorY);
        if (structureCheck.notReady) {
            return SiteCandidate.notReady(structureCheck.reason);
        }
        if (structureCheck.reason != null) {
            return SiteCandidate.refused(structureCheck.reason);
        }

        OrientationScore orientation = chooseOrientation(level, center, radius, floorY);
        Plan plan = buildPlan(requestPos, center, radius, gap, floorY, medianY,
                orientation.rotation, manualRadio, surfaceAirY, surfaceStates, layout);

        String blocked = CampSiteChecks.checkPreparationZone(level, plan, manualRadio);
        if (blocked != null) {
            return SiteCandidate.refused(blocked);
        }
        return SiteCandidate.accepted(plan, orientation);
    }

    /**
     * Собрать план для уже выбранных центра, высоты и ориентации.
     *
     * @param requestPos    исходная точка запроса
     * @param center        выбранный центр
     * @param radius        радиус лагеря
     * @param floorY        выбранный ярус пола
     * @param medianY       медиана высот площадки
     * @param layoutRotation поворот локальной сетки
     * @param radioAnchor   ставится ли в лагере радио-блок (ручной путь)
     * @param surfaceAirY   карта высот
     * @param surfaceStates карта поверхностных блоков
     * @return готовый план
     */
    private static Plan buildPlan(BlockPos requestPos, BlockPos center, int radius, int gap,
                                  int floorY,
                                  int medianY, Rotation layoutRotation, boolean radioAnchor,
                                  int[] surfaceAirY, BlockState[] surfaceStates,
                                  CampModuleGrid.Layout layout) {
        int side = radius * 2;
        // Двор занимает 2r+1 клетку (0..side): раскладка центруется по стороне,
        // а не по номеру последней строки, иначе модули уезжают на клетку.
        // Отступ до забора — постоянный {@link CampModuleGrid#FENCE_GAP}:
        // плац палаток ставится строкой ниже прохода перед дверями, и при
        // большем зазоре он уезжает с обвода двора.
        List<CampModuleGrid.ModuleCell> placed = layout.cells(side + 1, gap);
        CampModuleGrid.ModuleCell farmCell = placed.stream()
                .filter(cell -> cell.module().kind() == CampModuleGrid.Kind.FARM)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("в раскладке лагеря нет фермы"));
        CampModuleGrid.ModuleCell storageCell = placed.stream()
                .filter(cell -> cell.module().kind() == CampModuleGrid.Kind.STORAGE)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("в раскладке лагеря нет склада"));
        CampModuleGrid.ModuleCell warehouseCell = placed.stream()
                .filter(cell -> cell.module().kind() == CampModuleGrid.Kind.WAREHOUSE)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("в раскладке лагеря нет склада-ангара"));
        CampShape.Rect plaza = CampModuleGrid.tentPlaza(placed, layout.westSide(), gap);
        // Вышку ставим с противоположной плацу стороны: иначе карман под неё
        // съел бы клетки, на которых стоит проулок палаток.
        CampShape.Side towerSide = layout.westSide() ? CampShape.Side.EAST : CampShape.Side.WEST;
        // Дерево-модуль выпадает в одном лагере из четырёх: площадка 5x5 у
        // южной стены — украшение, а не необходимость, и в тесном дворе она
        // отнимает место у прохода.
        boolean treeModule = new Random(center.asLong() ^ 0x7A2EL).nextInt(4) == 0;
        CampShape shape = CampModuleGrid.courtyard(placed, radius, gap, towerSide, plaza,
                treeModule);
        // Ворота — на южном крае обвода, ближе к оси лагеря: у ступенчатого
        // двора южная строка короче квадратной, и клетку (radius, side) там
        // просто нет.
        CampShape.Segment gateWall = gateWall(shape);
        int gateZ = gateWall != null ? gateWall.fixed() : shape.maxZ();
        int gateX = gateWall != null ? gateCellX(gateWall, radius) : radius;
        CampWatchtowerLayout watchtower = watchtowerFor(shape, gateX, gateZ, radius, placed,
                center, towerSide);
        CampWallPlan wall = CampWallPlan.of(shape, new Random(center.asLong()),
                gateX, gateZ, watchtower);
        CampWallPlan.Gate gate = wall.gate();
        BlockPos gatePos = gate != null
                ? worldFromLocal(center, radius, layoutRotation,
                        gate.segment().xAt(gate.center()), gate.segment().zAt(gate.center()), floorY)
                : worldFromLocal(center, radius, layoutRotation, gateX, gateZ, floorY);
        BlockPos watchtowerPos = worldFromLocal(center, radius, layoutRotation,
                watchtower.centerX(), watchtower.centerZ(), floorY);
        BlockPos farmPos = worldFromLocal(center, radius, layoutRotation,
                farmCell.centerX(), farmCell.centerZ(), floorY - 1);
        BlockPos storagePos = worldFromLocal(center, radius, layoutRotation,
                storageCell.centerX(), storageCell.centerZ(), floorY - 1);
        BlockPos warehousePos = worldFromLocal(center, radius, layoutRotation,
                warehouseCell.centerX(), warehouseCell.centerZ(), floorY - 1);

        Rotation watchtowerRotation = rotationForFacing(
                layoutRotation.rotate(intoCamp(watchtower.side())), WATCHTOWER_LADDER_SIDE);
        Rotation farmRotation = rotationForFacing(
                layoutRotation.rotate(Direction.SOUTH), FARM_ENTRANCE);
        Rotation storageRotation = rotationForFacing(
                layoutRotation.rotate(Direction.SOUTH), STORAGE_ENTRANCE);
        Rotation warehouseRotation = rotationForFacing(
                layoutRotation.rotate(Direction.SOUTH), WAREHOUSE_ENTRANCE);
        Rotation workshopRotation = rotationForFacing(
                layoutRotation.rotate(Direction.SOUTH), WORKSHOP_ENTRANCE);

        return new Plan(requestPos, center, radius, gateX, gateZ, floorY, medianY, layoutRotation,
                watchtowerRotation, farmRotation, storageRotation, warehouseRotation,
                workshopRotation,
                gatePos, watchtowerPos,
                farmPos, storagePos, warehousePos, watchtower,
                surfaceAirY, surfaceStates, spansFor(side, radius, center), layout,
                shape, toWorldShape(shape, center, radius, layoutRotation), wall,
                plaza.x(), plaza.z(), treeModule);
    }

    /**
     * Южная стена для ворот: самый длинный южный отрезок обвода.
     *
     * <p>Строка {@code shape.maxZ()} для этого не годится: у двора бывают
     * выступы южнее основной стены (площадка под дерево), и ворота вставали
     * на торец выступа шириной в пять клеток.
     */
    private static CampShape.Segment gateWall(CampShape shape) {
        CampShape.Segment best = null;
        for (CampShape.Segment segment : shape.segments()) {
            if (segment.side() != CampShape.Side.SOUTH
                    || segment.length() < CampWallPlan.GATE_WIDTH) {
                continue;
            }
            if (best == null || segment.length() > best.length()) {
                best = segment;
            }
        }
        return best;
    }

    /**
     * Клетка стены для створек: ближайшая к оси лагеря.
     *
     * <p>На квадратном дворе это ровно {@code radius}; у ступенчатого обвода
     * стена короче, и клетку надо искать по ней.
     */
    private static int gateCellX(CampShape.Segment wall, int radius) {
        int best = wall.from();
        int bestDistance = Integer.MAX_VALUE;
        for (int i = 0; i < wall.length(); i++) {
            int x = wall.xAt(i);
            int distance = Math.abs(x - radius);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = x;
            }
        }
        return best;
    }

    /**
     * Развернуть форму двора в мировые клетки вокруг центра.
     *
     * <p>Запись лагеря хранит форму в мировых осях, поэтому поворот планировки
     * применяется здесь один раз, а не при каждой проверке клетки.
     */
    private static CampShape toWorldShape(CampShape local, BlockPos center, int radius,
                                          Rotation rotation) {
        long[] keys = new long[local.cellCount()];
        int i = 0;
        for (int[] cell : local.cells()) {
            BlockPos world = worldFromLocal(center, radius, rotation, cell[0], cell[1], 0);
            keys[i++] = CampShape.key(
                    world.getX() - center.getX() + radius,
                    world.getZ() - center.getZ() + radius);
        }
        return CampShape.ofKeys(keys);
    }

    /**
     * Место вышки: свободный участок стены.
     *
     * <p>Заняты клетки модулей, резерв костра в центре двора и рама ворот:
     * вышка не должна резать комнаты, костёр и опоры створок. Сид — от центра
     * площадки, как у пролётов, поэтому рисунок лагеря воспроизводим.
     */
    private static CampWatchtowerLayout watchtowerFor(CampShape shape, int gateX, int gateZ,
                                                      int radius,
                                                      List<CampModuleGrid.ModuleCell> placed,
                                                      BlockPos center,
                                                      CampShape.Side towerSide) {
        Set<Long> blocked = new HashSet<>();
        for (CampModuleGrid.ModuleCell cell : placed) {
            for (int dx = 0; dx < CampModuleGrid.MODULE_WIDTH; dx++) {
                for (int dz = 0; dz < CampModuleGrid.MODULE_WIDTH; dz++) {
                    blocked.add(CampWatchtowerLayout.cellKey(cell.x() + dx, cell.z() + dz));
                }
            }
        }
        for (int dx = -CampModuleGrid.CAMPFIRE_HALF; dx <= CampModuleGrid.CAMPFIRE_HALF; dx++) {
            for (int dz = -CampModuleGrid.CAMPFIRE_HALF; dz <= CampModuleGrid.CAMPFIRE_HALF; dz++) {
                blocked.add(CampWatchtowerLayout.cellKey(radius + dx, radius + dz));
            }
        }
        // Рама ворот шириной пять клеток плюс клетка запаса с каждой стороны:
        // встань вышка ногой вплотную к опоре створек, на стене оказались бы
        // две колонны рядом, а глухая панель проёма — внутри квадрата вышки.
        for (int x = gateX - 3; x <= gateX + 3; x++) {
            blocked.add(CampWatchtowerLayout.cellKey(x, gateZ));
        }
        // Карман вырезан ровно по габариту вышки, поэтому место в нём
        // известно заранее: перебор обвода оставлен для старых лагерей без
        // кармана. Иначе вышка садилась в угол кармана, а по его краям
        // оставались огрызки обвода с лишними столбами.
        CampWatchtowerLayout pocket = CampWatchtowerLayout.pocket(shape, towerSide);
        if (pocket != null && !pocket.overlaps(blocked)) {
            return pocket;
        }
        return CampWatchtowerLayout.choose(shape, blocked, center.asLong(), towerSide);
    }

    /** Направление от обвода внутрь двора — туда смотрит вход вышки. */
    private static Direction intoCamp(CampShape.Side side) {
        return switch (side) {
            case NORTH -> Direction.SOUTH;
            case SOUTH -> Direction.NORTH;
            case WEST -> Direction.EAST;
            case EAST -> Direction.WEST;
        };
    }

    /**
     * Расстановка опор стены: пролёты 3–5 панелей, рама ворот закреплена.
     *
     * <p>Рама ворот стоит на клетках {@code radius±2} — их нельзя сдвигать,
     * иначе створки повиснут между опорами. Сид берётся от центра, поэтому
     * рисунок стены стабилен для одного и того же места.
     */
    private static CampSpanLayout.Spans spansFor(int side, int radius, BlockPos center) {
        int[] gateFrame = {radius - 2, radius + 2};
        return CampSpanLayout.adaptive(side, gateFrame, new Random(center.asLong()));
    }

    /** Результат оценки одного центра. */
    private static final class SiteCandidate {

        private final Plan plan;
        private final String refusal;
        private final OrientationScore orientation;
        private final boolean notReady;

        private SiteCandidate(Plan plan, String refusal, OrientationScore orientation,
                              boolean notReady) {
            this.plan = plan;
            this.refusal = refusal;
            this.orientation = orientation;
            this.notReady = notReady;
        }

        private static SiteCandidate accepted(Plan plan, OrientationScore orientation) {
            return new SiteCandidate(plan, null, orientation, false);
        }

        private static SiteCandidate refused(String refusal) {
            return new SiteCandidate(null, refusal, null, false);
        }

        private static SiteCandidate notReady(String reason) {
            return new SiteCandidate(null, reason, null, true);
        }
    }

    /**
     * Итоговая оценка допустимого центра.
     *
     * <p>Сравнение лексикографическое, без весов: сначала качество подхода к
     * воротам, затем расстояние центра от запроса, затем координаты. Поэтому
     * исходная точка выигрывает при равном рельефе, а выбор остаётся
     * воспроизводимым.
     */
    private static final class SiteScore {

        private final Plan plan;
        private final OrientationScore orientation;
        private final int distance;

        private SiteScore(Plan plan, OrientationScore orientation) {
            this.plan = plan;
            this.orientation = orientation;
            this.distance = CampSiteSearch.squareDistance(plan.getCenter(), plan.getRequestPos());
        }

        private boolean isBetterThan(SiteScore other) {
            if (this.orientation.isBetterThan(other.orientation)) {
                return true;
            }
            if (other.orientation.isBetterThan(this.orientation)) {
                return false;
            }
            if (this.distance != other.distance) {
                return this.distance < other.distance;
            }
            BlockPos a = this.plan.getCenter();
            BlockPos b = other.plan.getCenter();
            if (a.getX() != b.getX()) {
                return a.getX() < b.getX();
            }
            return a.getZ() < b.getZ();
        }
    }

    /**
     * Перевести локальную клетку планировки в мировую точку.
     *
     * <p>Локальное смещение от центра поворачивается на {@code rotation}.
     * Направления берутся у {@link Rotation#rotate(Direction)}, поэтому
     * планировщик использует ровно тот же поворот, что и вставка шаблонов.
     *
     * @param center   центр площадки
     * @param radius   радиус лагеря
     * @param rotation поворот локальной сетки
     * @param localX   локальная клетка по X
     * @param localZ   локальная клетка по Z
     * @param y        ярус в мире
     * @return мировая точка
     */
    private static BlockPos worldFromLocal(BlockPos center, int radius, Rotation rotation,
                                           int localX, int localZ, int y) {
        int worldX = center.getX();
        int worldZ = center.getZ();
        int dx = localX - radius;
        if (dx != 0) {
            Direction step = rotation.rotate(dx > 0 ? Direction.EAST : Direction.WEST);
            worldX += step.getStepX() * Math.abs(dx);
            worldZ += step.getStepZ() * Math.abs(dx);
        }
        int dz = localZ - radius;
        if (dz != 0) {
            Direction step = rotation.rotate(dz > 0 ? Direction.SOUTH : Direction.NORTH);
            worldX += step.getStepX() * Math.abs(dz);
            worldZ += step.getStepZ() * Math.abs(dz);
        }
        return new BlockPos(worldX, y, worldZ);
    }

    /**
     * Выбрать сторону ворот по удобству подхода.
     *
     * @param level  серверный уровень
     * @param center центр площадки
     * @param radius радиус лагеря
     * @param floorY выбранный ярус пола
     * @return оценка лучшей стороны (вместе с её поворотом)
     */
    private static OrientationScore chooseOrientation(ServerLevel level, BlockPos center,
                                                      int radius, int floorY) {
        OrientationScore best = null;
        for (Direction facing : ORIENTATIONS) {
            OrientationScore candidate =
                    evaluateOrientation(level, center, radius, floorY, facing);
            if (best == null || candidate.isBetterThan(best)) {
                best = candidate;
            }
        }
        return best;
    }

    /**
     * Оценить подход к воротам для одной стороны.
     *
     * <p>Оценка повторяет правила генератора, но ничего не меняет в мире:
     * коридор шириной {@link #APPROACH_WIDTH} идёт от стены наружу на
     * {@link CampTuning#CAMP_CLEAR_MARGIN} клеток, поверхность ведётся от
     * уровня двора с шагом не более {@link #APPROACH_STEP_LIMIT}, верхняя
     * граница — уровень поверхности двора.
     *
     * <p>Считаются три величины: клетки без подхода (жидкость или пустота),
     * суммарный объём правок рельефа и суммарное отклонение натурального
     * грунта от уровня двора. Все клетки коридора равноценны: отдельные веса
     * не вводятся, а клетка с жидкостью исключает сторону из первого
     * приоритета.
     *
     * @param level  серверный уровень
     * @param center центр площадки
     * @param radius радиус лагеря
     * @param floorY выбранный ярус пола
     * @param facing сторона ворот (наружу)
     * @return оценка стороны
     */
    private static OrientationScore evaluateOrientation(ServerLevel level, BlockPos center,
                                                        int radius, int floorY, Direction facing) {
        int halfWidth = APPROACH_WIDTH / 2;
        int margin = CampTuning.CAMP_CLEAR_MARGIN;
        int courtyardY = floorY - 1;
        Direction lateral = facing.getClockWise();
        int[] previous = new int[halfWidth * 2 + 1];
        Arrays.fill(previous, courtyardY);

        int blocked = 0;
        int rework = 0;
        int deviation = 0;

        for (int step = 1; step <= margin; step++) {
            for (int offset = -halfWidth; offset <= halfWidth; offset++) {
                int distance = radius + step;
                int x = center.getX() + facing.getStepX() * distance
                        + lateral.getStepX() * offset;
                int z = center.getZ() + facing.getStepZ() * distance
                        + lateral.getStepZ() * offset;
                int groundY = CampTerrainProbe.findGroundY(level, x, z);
                if (groundY == CampTerrainProbe.FLUID_FOUND
                        || groundY == CampTerrainProbe.NO_GROUND) {
                    // Подхода здесь нет: подсыпка жидкость не заменяет, а
                    // опорой для следующей строки остаётся прежний уровень.
                    blocked++;
                    continue;
                }
                int index = offset + halfWidth;
                deviation += Math.abs(groundY - courtyardY);
                int maxY = Math.min(previous[index] + APPROACH_STEP_LIMIT, courtyardY);
                int minY = previous[index] - APPROACH_STEP_LIMIT;
                int result;
                if (groundY > maxY) {
                    result = maxY;
                } else if (groundY < minY) {
                    result = minY;
                } else {
                    result = groundY;
                }
                rework += Math.abs(groundY - result);
                previous[index] = result;
            }
        }

        return new OrientationScore(rotationForFacing(facing, Direction.SOUTH),
                blocked, rework, deviation);
    }

    /**
     * Оценка одной ориентации лагеря.
     *
     * <p>Сравнение лексикографическое, без весов: сначала отсутствие
     * непроходимых клеток, затем объём правок рельефа, затем отклонение
     * натурального грунта. Полное совпадение решает порядок
     * {@link #ORIENTATIONS} — юг остаётся предпочтительным, как и раньше.
     */
    private static final class OrientationScore {

        private final Rotation rotation;
        private final int blockedCells;
        private final int reworkBlocks;
        private final int terrainDeviation;

        private OrientationScore(Rotation rotation, int blockedCells, int reworkBlocks,
                                 int terrainDeviation) {
            this.rotation = rotation;
            this.blockedCells = blockedCells;
            this.reworkBlocks = reworkBlocks;
            this.terrainDeviation = terrainDeviation;
        }

        private boolean isBetterThan(OrientationScore other) {
            if ((this.blockedCells == 0) != (other.blockedCells == 0)) {
                return this.blockedCells == 0;
            }
            if (this.blockedCells != other.blockedCells) {
                return this.blockedCells < other.blockedCells;
            }
            if (this.reworkBlocks != other.reworkBlocks) {
                return this.reworkBlocks < other.reworkBlocks;
            }
            return this.terrainDeviation < other.terrainDeviation;
        }
    }

    /**
     * Медиана высот клеток площадки.
     *
     * <p>При чётном количестве клеток медиана — среднее двух центральных
     * значений, округлённое до целого яруса: пол двора обязан быть целым
     * блоком, а дробный результат сдвинул бы выравнивание на полблока.
     *
     * @param values высоты клеток (включая грунт под исходным радио)
     * @param count  сколько значений заполнено
     * @return медианный первый воздушный ярус над поверхностью
     */
    private static int median(int[] values, int count) {
        int[] sorted = Arrays.copyOf(values, count);
        Arrays.sort(sorted);
        int mid = sorted.length / 2;
        if (sorted.length % 2 == 1) {
            return sorted[mid];
        }
        return (int) Math.round((sorted[mid - 1] + sorted[mid]) / 2.0D);
    }

    /**
     * Поворот, при котором сторона входа модуля направлена в {@code desired}.
     *
     * <p>{@link Rotation#rotate(Direction)} переводит горизонтальный вектор в
     * повёрнутый, поэтому искомый поворот — тот, для которого
     * {@code rotation.rotate(entrance) == desired}. Сравнение идёт по факту,
     * а не через разность углов: у {@code Direction} нет порядкового номера
     * по кругу, и арифметика над {@code get2DDataValue()} дала бы неверный
     * результат для пар «север/юг».
     *
     * @param desired  направление, куда должен смотреть вход модуля
     * @param entrance сторона шаблона, на которой у него вход
     * @return поворот для {@code StructurePlaceSettings}
     */
    private static Rotation rotationForFacing(Direction desired, Direction entrance) {
        if (Rotation.CLOCKWISE_90.rotate(entrance) == desired) {
            return Rotation.CLOCKWISE_90;
        }
        if (Rotation.CLOCKWISE_180.rotate(entrance) == desired) {
            return Rotation.CLOCKWISE_180;
        }
        if (Rotation.COUNTERCLOCKWISE_90.rotate(entrance) == desired) {
            return Rotation.COUNTERCLOCKWISE_90;
        }
        return Rotation.NONE;
    }
}