---
name: survivalpoints
description: "SurvivalPoints (Forge 1.20.1): сборка и тесты на этой машине, цепочка ассетов нового блока, генерация лагерей и мебель TaCZ."
---
## Skill: SurvivalPoints (survivalpoints)
# SurvivalPoints — Forge 1.20.1, Java 17

## Сборка (проверено 2026-12-07)
Ниже — рецепт и счётчики на 2026-12-07; числа устаревают молча, сверять с текущим прогоном.
На 2026-12-10 работал и другой запуск: JDK 17 в `JAVA_HOME`/`PATH` плюс ASCII-путь в `TMP`,
без `noclient.gradle` (`compileJava` и `test` проходят); для прогонов с настоящим TaCZ —
`--init-script tools/taczdev.gradle` (в логе было `All 76 required tests passed`).
Оба рецепта — рабочие варианты, а не единственный путь.
Без флагов падает `Could not find or load main class ...worker.GradleWorkerMain`: кириллица в `C:\Users\Данил\` ломает argfile форкнутых воркеров. JDK по умолчанию (21) для воркеров не годится.

```bash
F="-Dorg.gradle.java.home=C:\\Program Files\\Eclipse Adoptium\\jdk-17.0.6.10-hotspot"
J="-Dorg.gradle.jvmargs=-Xmx3G -Dfile.encoding=Cp1251"
./gradlew cleanTest test --offline --init-script tools/noclient.gradle "$F" "$J"   # 189 тестов
./gradlew runGameTestServer --offline --init-script tools/noclient.gradle "$F" "$J" # 75 GameTest, ~45 с
```

- `tools/noclient.gradle` срезает клиентские моды; без него сервер падает до загрузки мода: миксин TaCZ (`tacz.mixins.json:common.LivingEntityMixin`) ищет SRG `m_8119_()V`.
- **Опасно:** init-скрипт в `buildFinished` безусловно удаляет `libs/zombieawareness-*.jar`. Перед прогоном делать копию, иначе локальный jar теряется (так уже случилось).
- GameTest требует `run/gameteststructures/` = копия `data/survivalpoints/gameteststructures/*` (snbt + `farmersessiongametests/*.nbt`). Без неё: `Could not find structure file gameteststructures\empty3x3x3.snbt` — `StructureUtils` ищет файл в `<cwd>/gameteststructures/`.

## Ванильный код и ассеты
- Исходники: `C:\Users\Данил\.gradle\caches\forge_gradle\minecraft_user_repo\net\minecraftforge\forge\1.20.1-47.4.28_mapped_official_1.20.1\forge-1.20.1-47.4.28_mapped_official_1.20.1-sources.jar`
- Ассеты: `...\minecraft_repo\versions\1.20.1\client-extra.jar`
- `unzip -p <jar> <path>` — проверять поведение и модель до написания своего.

## Новый блок — цепочка
1. `init/ModBlocks.java` (DeferredRegister `BLOCKS`) · 2. `init/ModItems.java` (BlockItem) · 3. `init/ModCreativeTabs.java` (`output.accept`)
4. `assets/survivalpoints/blockstates/<id>.json` · 5. `models/block/<id>.json` + `models/item/<id>.json` (parent = block) · 6. `data/survivalpoints/loot_tables/blocks/<id>.json` · 7. `lang/en_us.json` **и** `ru_ru.json` · 8. теги в `data/minecraft/tags/blocks/`.

Ассеты пишутся руками в `src/main/resources` (`src/generated` пуст), папки `recipes/` в моде нет.

## Грабл 1.20.1 (проверено)
- `minecraft:climbable` и `minecraft:mineable/axe` — теги; ванильный `ladder` в обоих. Свой лестничный блок без `climbable` не работает.
- blockstate можно писать только по `facing`: ванильный `ladder.json` не перечисляет `waterlogged`.
- `LadderBlock.canSurvive` → `relative(FACING.getOpposite())`; `FACING` смотрит от стены, модель для `facing=north` на задней кромке (z≈15.2), повороты `y: 90/180/270`.
- `LivingEntity.getBedOrientation()` без кровати возвращает `Direction.UP`, не null (`LivingEntity.java:3250`).

## Мастерская: мебель TaCZ (2026-12-10)
Источник — `javap` по `libs/tacz-forge-1.20.1-1.2.0-hotfix.jar` и дамп живого мира.

- `tacz:gun_smith_table` — двухблочный, `part=foot/head` (`GunSmithTableBlockB`: `isRoot` = `part==foot`,
  сосед по `getNeighbourDirection`). `tacz:workbench_a` — одиночный блок, только `facing`.
  Состояния этих блоков не взаимозаменяемы: `part` есть не у всех.
- Направление модели задаёт рендерер (`GunSmithTableRenderer`: поворот Y 180 плюс `parseRotation`
  из `AbstractGunSmithTableBlock`), blockstate без вариантов, единственный вход — свойство `facing`.
- Наблюдение (одно, поэтому проверять дампом): при `facing=west` и дощатой стойке на севере спинка
  модели смотрела на юг, то есть спинка = против часовой от `facing`, фронт = по часовой.
  Ожидаемое состояние: фронт в открытую часть модуля, спинка в стойку `sp:plank_section`.
- Пару стола может разорвать: вторую клетку занимает `sp:tent_red` или `tacz:ammo_storage`,
  тогда в мире остаётся одна половина и стол рисуется не там.
- `workshop_lvl1.nbt` записан не в ванильном порядке: палитра лежит после `blocks`, перед `DataVersion`,
  наивный парсер рассинхронизируется. Раскладку модуля проверять по миру после генерации.
- Дамп: `node tools/debug/blocks.js <x1> <y1> <z1> <x2> <y2> <z2> --only tacz,plank,tent`
  (сам находит свежий мир, регион и чанк). Пример на живом сейве: `-8 -62 -18 2 -55 -8`.

## Гипотезы из других чатов
Непроверенные утверждения (в том числе список флакующих тестов) вынесены в
`.mlai/learned/unverified-notes.md`. За факт их не считать, пока не сверены с кодом или прогоном;
здесь они не дублируются, чтобы не читались заодно с проверенными правилами.

## Достоверность этого файла
- Любое утверждение выше — **гипотеза до сверки**, даже с датой. При расхождении с кодом, дампом мира
  или логом прогона правы они; заметку править в той же задаче.
- **Критерий:** правило, имя блока или конвенция подтверждены кодом или выводом команды; неподтверждённое
  либо помечено датой и источником, либо унесено в `unverified-notes.md`.
  *Почему:* выдуманная конвенция уводит правку в сторону.
- **Критерий:** путь, версия и число тестов сверены с текущим прогоном; если нет — считаются устаревшими.
  *Когда:* файл старше последней сборки. *Почему:* пути и счётчики тестов устаревают молча.
- **Критерий:** правило сформулировано как «по умолчанию так, отклонение по просьбе», а не «никогда/всегда».
  *Почему:* абсолютная формулировка заставляет обходить правило вместо того, чтобы думать о задаче.

## Правила работы
Порядок работы, скорость прогонов и грабли — в `.mlai/CONVENTIONS.md`, здесь их
не дублировать.
