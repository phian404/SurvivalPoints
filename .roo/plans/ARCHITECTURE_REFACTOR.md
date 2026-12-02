# Рефакторинг архитектуры мода

Ветка: `refactor/architecture-tiers`, база — `master` (`8300f8a`).

## Зачем

Оценка структуры до рефакторинга — 6.5/10. Цель — 8.5+ по слоям и регистрации
без изменения игрового поведения. Требование: после каждого этапа
`compileJava` и `runGameTestServer` зелёные, поведение не меняется.

## Что мешает (замеры на `8300f8a`)

- `init/ModBlocks` держит три реестра сразу (BLOCKS, ITEMS, BLOCK_ENTITY_TYPES),
  из-за чего `ModEntities` зависит от `ModBlocks.ITEMS` — перекрёстная связь
  регистрации. `ModEntities.BASE_GUARDIAN_LAYER` — мёртвое не-final поле,
  дубль `ModModelLayers.BASE_GUARDIAN_LAYER`.
- `ModModelLayers` и `ModConstants` лежат в корне пакета, хотя вся регистрация
  в `init`.
- `client/ModEntityRenderers` — 585 строк: регистрация рендереров, классы моделей
  (`GuardianModel`, `SurvivorModel`), настройка наложения рук и подписи имён
  в одном файле.
- `camp/CampGenerator` — 2000 строк: работа с деревьями и рельефом (вырубка,
  кромка, сглаживание, подход к воротам) перемешана с постановкой блоков лагеря.

## Этапы

### 1. init: разделить реестры

- `init/ModItems` — реестр предметов, блочные предметы, отладочные предметы,
  яйца призыва.
- `init/ModBlockEntities` — реестр блок-сущностей.
- `init/ModBlocks` — только блоки.
- `ModModelLayers` переезжает в `init`, мёртвое поле в `ModEntities` удаляется.
- `ModEntities` больше не зависит от `ModBlocks`.
- `SurvivalPointsMod` регистрирует четыре реестра явно.

Проверка: `compileJava`, GameTest. Идентификаторы реестра не меняются,
поэтому сохранения и данные мира не затрагиваются.

### 2. client: вынести модели и рендереры

- `client/model/GuardianModel`, `client/model/SurvivorModel` — из вложенных
  классов `ModEntityRenderers`.
- `client/render/GuardianRenderer`, `client/render/SurvivorNpcRenderer` —
  анонимные рендереры вместе с их комментариями.
- `ModEntityRenderers` остаётся точкой подписки на `RegisterRenderers` и держит
  только выбор класса по типу сущности.

Проверка: `compileJava`, GameTest; в игре — вид стража и NPC, наложение оружия.

### 3. camp: вынести рельеф из генератора — отложено

`CampGenerator` смешивает работу с деревьями/рельефом (~1100 строк) и
постановку блоков лагеря. Предложенное выделение `CampTerrainEditor` требует
перенести вместе с методами ещё и общий блок констант (`TREE_*`, `EDGE_*`,
`TRUNK_*`, `CANOPY_*`) и `isReplaceableSoft`/`isNaturalTerrain`, то есть
переписать больше половины файла. Делать это одним механическим переносом
без отдельного прогона лагерных сценариев — риск, который не оправдан
ради структуры. Этап вынесен в отдельную задачу: сначала покрыть
`CampGenerator` GameTest-сценариями генерации, потом резать.

Проверка при выполнении: `compileJava`, GameTest (`camp` сценарии), в игре —
генерация лагеря.

## Критерии приёмки

- `compileJava --offline` — BUILD SUCCESSFUL.
- `runGameTestServer --offline --init-script /tmp/noclient.gradle` — все
  обязательные тесты зелёные, несколько прогонов подряд.
- Ни один реестровый id, NBT-ключ и публичный API игры не переименован.
- Каждый этап — отдельный коммит, чтобы регресс можно было откатить точечно.
