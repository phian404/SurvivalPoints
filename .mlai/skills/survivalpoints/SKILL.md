---
name: survivalpoints
description: "SurvivalPoints (Forge 1.20.1): сборка на этой машине, тесты/GameTest и цепочка ассетов нового блока."
---
## Skill: SurvivalPoints (survivalpoints)
# SurvivalPoints — Forge 1.20.1, Java 17

## Сборка (проверено 2026-12-07)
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

## Из другого чата (не перепроверял здесь)
- Шаблоны структур читаются только gzip; несжатый `.nbt` = «шаблон не найден».
- `setPathfindingMalus(DANGER_FIRE, -1)` блокирует навигацию вокруг костра.
- Флакуют под нагрузкой: `head_turns_are_smooth`, `look_helper_turns_plain_mob_head`, `guard_returns_to_post_after_combat`, `real_farm_harvested_from_one_station`.

## Достоверность этого файла
- **Критерий:** правило, имя блока или конвенция из этого файла подтверждены кодом или выводом команды; неподтверждённое помечено «не проверял».
  *Почему:* выдуманная конвенция уводит правку в сторону.
- **Критерий:** путь, версия и число тестов сверены с текущим прогоном; если нет — считаются устаревшими.
  *Когда:* файл старше последней сборки. *Почему:* пути и счётчики тестов устаревают молча.

## Правила работы
Порядок работы, скорость прогонов и грабли — в `.mlai/CONVENTIONS.md`, здесь их
не дублировать.
