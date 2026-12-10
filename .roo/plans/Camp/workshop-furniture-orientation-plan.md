# Мастерская: ориентация и раскладка мебели TaCZ

> План правки. Шаблон `survivalpoints:workshop_lvl1` не меняется, бинарный NBT не трогается.

## 1. Цель и эталон

В комнате мастерской при любом повороте модуля и любом зеркале:

- дощатая стойка (`sp:plank_section`) — за спиной мебели;
- оружейный стол `tacz:gun_smith_table` (пара `part=foot/head`) — **слева** от фронта модуля;
- верстак патронов `tacz:workbench_a` — **справа** от фронта, вплотную к паре;
- обе группы стоят на дёрне, `BlockId` проставлен.

Эталон подтверждён владельцем: «оружейный стол слева от фронта», раскладку считаем в коде, NBT не правим.

Поправка к первой редакции плана: клетки шаблона этому эталону **уже соответствуют**. Наблюдатель стоит снаружи и смотрит в фронт, то есть в направлении, противоположном `front`: при `front=NORTH` он смотрит на юг, его правая рука — запад, то есть `x=1`. Там и лежит `workbench_a`. Стол на `x=2,3` — по левую руку. Дефект состоял не в перекосе клеток, а в двух других вещах: `facing` мебели не доворачивался под поворот модуля, и верстак патронов затирался парой (см. §2, «второй дефект»).

## 2. Установленные факты

**Модель стола (существующая проверка).** В [`gunsmithProblem()`](../../src/main/java/com/phian404/survivalpoints/gametest/CampGenerationGameTests.java:331) `tableFront = facing.getCounterClockWise()` трактуется как открытая комната (перед клеткой воздух), а `facing.getClockWise()` — как спинка (за клеткой не воздух). Значит:

- спинка = `facing.getClockWise()`;
- спинка должна смотреть в стойку → `facing = rackSide.getCounterClockWise()`.

**Сходимость пары.** TaCZ держит `head == foot.relative(facing)` и стирает половину в `updateShape` при нарушении. Пара обязана лежать вдоль `facing`.

**Стороны.** `Direction.getClockWise()`: `NORTH→EAST`, то есть по часовой = вправо при взгляде по направлению. Слева от фронта = `front.getCounterClockWise()`.

**Авторская раскладка шаблона** (5×5×5, `y=1`):

| клетка | блок |
|---|---|
| `x=1..3, z=4` | `sp:plank_section[axis=x]` (стойка) |
| `x=1, z=3` | `tacz:workbench_a` |
| `x=2, z=3` | `tacz:gun_smith_table[facing=east, part=foot]` |
| `x=3, z=3` | `tacz:gun_smith_table[facing=east, part=head]` |
| `z=0` | вход `dirt_path`, север |

Авторский фронт = `NORTH` (мебель севернее стойки). Проверка: `counterClockWise(SOUTH) = EAST` — совпадает с авторским `facing=east`. Правило воспроизводит шаблон, а не борется с ним.

**Следствие.** Три клетки группы — `x=1..3`; нога пары лежит в центре габарита по X (`x=2`), группа сдвинута на клетку от центра в глубину (ряд `z=3` при центре `z=2`), то есть в сторону, противоположную фронту. Раскладка воспроизводится из `front` без чтения мира.

**Второй дефект, независимый от ориентации.** В [`enforceModdedFurniture()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:482) [`placeWorkbenchA()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:807) идёт раньше [`placeGunSmithPair()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:589). Пара перезаписывает клетку верстака, обе клетки попадают в `wanted`, чистка молчит → `workbench_a` исчезает. Дамп мира это подтверждает: `workbench_a` в габарите модуля отсутствует.

**Почему не править NBT.** TaCZ не переопределяет `rotate`/`mirror`, поэтому [`alignModdedFacings()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:274) остаётся нужен при любом шаблоне. Зеркало комнаты (`Mirror.FRONT_BACK` из [`mirrorToOuterWall()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampGenerator.java:1704)) переставляет клетки шаблона, и перекос возвращается. Готового редактора gzip-NBT в проекте нет — это новый инструмент ради обхода.

## 3. Целевая раскладка в коде

Всё считается из трансформации вставки, без сканирования мира:

```
front  = moddedFacing(Direction.NORTH, rotation, mirror)   // авторский фронт шаблона
facing = front.getClockWise()                              // ось пары
foot   = центр габарита по XZ (y = box.minY() + 1).relative(front.getOpposite())
head   = foot.relative(facing)
bench  = foot.relative(facing.getOpposite())
```

Проверка на шаблоне без поворота: `front=NORTH` → `facing=EAST` → `foot=(2,3)`, `head=(3,3)`, `bench=(1,3)` — ровно авторские клетки. Спинка пары (`facing.getClockWise()` = `SOUTH`) упирается в `plank_section` на `z=4`, перед парой (`facing.getCounterClockWise()` = `NORTH`) воздух комнаты.

Первая редакция плана считала `head = центр` и `bench = head.relative(facing)`; это сдвигало группу на клетку к входу, роняло проверку «за клеткой стойка» в [`gunsmithProblem()`](../../src/main/java/com/phian404/survivalpoints/gametest/CampGenerationGameTests.java:331) и ставило верстак с левой руки наблюдателя. Формулы выше исправлены по факту.

Единственная константа — авторский фронт `NORTH`. Она же зафиксирована в таблице раскладки выше и в [`placeWorkshops()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampGenerator.java:1560).

## 4. Шаги

1. **[`CampStructurePlacer`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:57)** — переписать [`placeGunSmithPair()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:589) под формулы из §3: принимает `rotation`, `mirror`, пишет обе половины одной парой `setBlock`, кладёт клетки в `wanted`, вызывает `ensureBlockId` и `grassUnder`. Поиск по миру не выполняется.
2. **Там же** — переставить порядок в [`enforceModdedFurniture()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:482): пара → верстак → чистка незваной мебели → дёрн → `ensureBlockIds`. Обе группы клеток обязаны попасть в `wanted` до чистки. Это устраняет исчезновение `workbench_a`.
3. **Там же** — переписать [`placeWorkbenchA()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:807): ставить верстак в вычисленную клетку `bench`, а не искать `workbench_a` в габарите. `facing` верстака — `front` (передом в комнату), как требует [`ammoBenchProblem()`](../../src/main/java/com/phian404/survivalpoints/gametest/CampGenerationGameTests.java:423).
4. **Удалить** потерявшие смысл методы: [`alignGunSmithPair()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:335), [`placePairFromTemplate()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:648), [`findWorkbench()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:621), [`rackSide()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:712), [`repairGunSmithFromWorld()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:752), [`pairCellsFree()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:689). Причина: раскладка больше не выводится из состояния мира.
5. **Сохранить** публичные [`gunSmithFacing()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:401) и [`gunSmithFootCell()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:420): на них держится [`expectGunSmithPairFacing()`](../../src/main/java/com/phian404/survivalpoints/gametest/CampGenerationGameTests.java:840).
6. **[`repairModdedFurniture()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:873)** — свести к [`removeLoneHalves()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:905) и [`ensureBlockIds()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:523). Восстановление раскладки здесь шло без `rotation/mirror`, то есть по осям мира — это была догадка, а не контракт. Клетки вернёт следующий `placeModule`, как и записано в javadoc самого метода.
7. **[`ammoBenchProblem()`](../../src/main/java/com/phian404/survivalpoints/gametest/CampGenerationGameTests.java:397)** — ужесточить проверку «верстак вплотную»: сейчас принимаются оба торца пары (`atTableEnd`, строка 447). Требовать ровно `bench == foot.relative(tableFacing.getOpposite())`, где `foot = head.relative(tableFacing.getOpposite())`. Это единственное место, которое ловит перекос стороны, поэтому без ужесточения регресс не отловится. Ожидание по голове (`tableHead.relative(tableFacing)`) не годится: эта клетка — стойка либо проход.
8. **Комментарии** в [`placeWorkshops()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampGenerator.java:1566), утверждающие, что значения шаблона записаны «под доворот 180°», привести к факту: `facing` мебели задаёт код, шаблонные значения служебные.

## 5. Проверки

1. `gradlew.bat compileJava --offline --console=plain` — сборка.
2. `gradlew.bat test --offline` — юнит-тесты, если затронутые классы покрыты.
3. Игровой прогон `runGameTestServer` — только по прямому запросу владельца. Экран успеха: [`gunsmithProblem()`](../../src/main/java/com/phian404/survivalpoints/gametest/CampGenerationGameTests.java:271) и [`ammoBenchProblem()`](../../src/main/java/com/phian404/survivalpoints/gametest/CampGenerationGameTests.java:397) в батче `campSweep` не дают `failed!`.
4. Дамп по комнате мастерской после генерации:

   ```
   node tools/debug/blocks.js <x1> <y1> <z1> <x2> <y2> <z2> --only tacz,plank
   ```

   Ожидание: `workbench_a` присутствует ровно один, обе половины `gun_smith_table` соседние, спинка (`facing.getClockWise()`) упирается в `plank_section`, верстак патронов примыкает к ноге пары с противоположной голове стороны (`foot.relative(facing.getOpposite())`).

## 6. Критерий успеха

- Для поворотов `NONE`, `CLOCKWISE_90`, `CLOCKWISE_180`, `COUNTERCLOCKWISE_90` и обоих зеркал: оружейный стол слева от фронта, верстак патронов справа, стойка за спиной.
- `workbench_a` в габарите присутствует ровно один.
- Лишних половин `gun_smith_table` вокруг модуля нет.
- `facing` пары сходится с клетками: `head == foot.relative(facing)`.

## 7. Риски и границы

- **Константа авторского фронта.** Если шаблон переставят (стойку на другую сторону), константа `NORTH` станет неверной. Ловится шагом 4 проверок: спинка перестанет упираться в стойку. Альтернатива — искать `plank_section` в габарите; отвергнута, потому что возвращает сканирование мира и ветку «стойка не найдена».
- **Клетки группы.** Если шаблон изменит столбцы мебели, центр габарита перестанет совпадать с осью пары. Проверка та же — визуально и дампом.
- **`Mirror.FRONT_BACK`** больше не переставляет пару относительно верстака: обе группы выводятся из одного `front`.
- **Вне области.** `tacz:ammo_storage` в мире (`x=-6` при габарите `-3..1`) — мебель другого модуля, [`isTaczWorkbench()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:829) её не покрывает. Дефект существующий, этим планом не лечится.
- **Вне области.** Поворот `facing` у `ammo_storage` и прочей мебели TaCZ остаётся за [`alignModdedFacings()`](../../src/main/java/com/phian404/survivalpoints/camp/gen/CampStructurePlacer.java:274).

## 8. Ожидаемый эффект по коду

Правка в одном файле плюс один тест. Минус около 200 строк обходных путей (`alignGunSmithPair`, `placePairFromTemplate`, `rackSide`, `repairGunSmithFromWorld`, `pairCellsFree`) и минус ветка «найдём стойку, иначе fallback SOUTH». Раскладка становится одной формулой с одной именованной константой.
