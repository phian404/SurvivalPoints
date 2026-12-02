# План приведения кода стража и NPC в порядок

Составлен по анализу дерева на `feature/tacz-npc-aim-ready-gate` (tip `2cb9c83` + правки `3c45433`).
Цель — не переписать архитектуру, а снять узкие места, мешающие расширению.

## Оценка аспектов (из 10)

| Аспект | Балл | Главная причина |
|---|---|---|
| Структура пакетов | 7 | `init` смешивает 4 роли, цикл `entity` ↔ `init` (10 и 8 файлов) |
| Иерархия NPC | 6 | страж в обход `BaseSurvivorNpcEntity`, взгляд реализован дважды |
| `BaseGuardianEntity` | 4 | 3 394 строки, 174 метода, 149 public, ~900 строк диагностики |
| Пакет `init` | 5 | реестры + тюнинг + диагностика + команды в одном месте |
| AI-гоулы | 7 | отход продублирован по смыслу в трёх местах |
| Клиент | 7 | два бэкенда позы оправданы; клиент читает серверный тюнинг |
| `camp` | 7 | `CampGenerator` 2 000 + `CampSitePlanner` 1 539 строк |
| Дубликаты | 7 | копипасты мало, смысловые повторы есть |
| Диагностика | 5 | вросла в сущность, статическое глобальное состояние |
| Тесты | 8 | 31 GameTest; флейки поворота |
| **Готовность к расширению** | **6** | каждый следующий этап дороже предыдущего |

## Фазы

### P0. Гигиена репозитория — сделано
Удалён мусорный файл `e HEAD` из корня (попал в коммит `3ff6ca6`).

### P1. Вынести диагностику из стража (оценка 4 → 7)
Что выносится из `entity/BaseGuardianEntity.java`:
- поля-состояние диагностики (строки ~307–540):
  `airborneTicks`, `hangReported`, `wasAirborne`, `takeoffOperation`, `lastLandingTick`,
  `bounceCount`, `bounceReported`, `sinkingTicks`, `sinkingReported`, `prevGroundedDiag`,
  `lastGroundToggleY`, `lastGroundToggleTick`, `floatHangCount`, `airborneYSpan`,
  `floatHangReported`, `knockbackHangTicks`, `airPhaseMaxY`, `airPhaseStartY`,
  `knockbackReported`, `trailHead`, `trailSize`, `jumpSource`, `jumpCount`,
  `lastJumpTick`, `jumpingStreak`, `jumpingStreakReported`, `lastNavResetLogTick`,
  `jumpSourceCooldown`, `shotsFired`, `arrowsHit`, `damageDealt`,
  `lastHurtTick/lastHurtX/lastHurtZ`, `meleeSwingCount/meleeHitCount`;
- методы строк ~2680–3215: геттеры/сеттеры детектора, `pushMotionTrail`,
  `describeMotionTrail`, `clearMotionTrail`, `hasMotionTrail`, `dumpSnapshot`,
  `getBlockBelowName`, `getHeightAboveBlock`, `describePathEnd`, `isPathExhausted`,
  `describePathStatus`, `describePathTypes`, `describePostHitDisplacement`,
  `describeAttackCounters`, `recordMotionSample`, `resolveJumpSource`.

Как:
- новый класс `entity/GuardianDiagnostics` — состояние владеет сущность
  (`private final GuardianDiagnostics diagnostics`), а не статика;
- `GuardianHangDetector.check(guard)` → `GuardianHangDetector.check(guard, diagnostics)`;
- `dumpSnapshot` делегирует `diagnostics.dumpSnapshot(guard, reason)`;
- статические `GuardianSnapshot`/`GuardianTrace` остаются в `init` (их читают команды).

Поведение не меняется: ни один вынесенный метод не участвует в игровой логике,
кроме счётчиков (`shotsFired`, `arrowsHit`, `damageDealt`, `melee*`) — они остаются
вызовами биллинга из боевого кода, меняется только место хранения.

Проверка: `compileJava`, затем GameTest.

### P2. Разрезать оставшийся страж (оценка 7 → 8, после P1)
Блоки: бой (`updateWeaponRaised` 195, `performRangedAttack` 104), движение
(`strafeWithSpeed`, `moveDirectly`), ориентация (`faceTarget` 100, `turnTowardsYaw`),
синхронизация/еда. Состояние остаётся на сущности, классы получают его параметрами
за тик. Условная фаза: делать, если после P1 класс всё ещё не читается.

### P3. Разобрать `init` и разорвать цикл (оценка 5 → 8) — **сделано**
- `GuardDebugCommand`, `GuardianTraceCommand`, `CampDebugCommand` → `command`;
- `GuardianHangDetector`, `PerfDiagnostics`, `GuardianTrace`, `GuardianSnapshot` → `debug`;
- `GuardianTuning`, `GuardianFeatureFlags` → `config`; делить `GuardianTuning` на
  боевой/лагерный/клиентский не стали: это одна таблица констант с общими
  секциями, дробление дало бы три класса с перекрёстными ссылками;
- `ModEntityEvents` → `event`;
- в `init` остались только регистрации (`ModBlocks`, `ModEntities`, `ModEventBusEvents`,
  `ModCreativeTabs`).

Оставшаяся связь `entity` → `init`: `entity/role/RoleAssignmentService` импортирует
`init.ModEntities`. Это законное обращение к реестру, цикл по нему не замыкается.

### P4. Унифицировать взгляд NPC (оценка 6 → 8) — **сделано**
`entity/ai/NpcLookHelper` проверяет `instanceof BaseSurvivorNpcEntity` и для стража
молча падает на ванильный `LookControl`. Вынести `aimGaze/releaseGaze` в
`BaseSurvivorEntity` (или интерфейс), чтобы хелпер работал для всех NPC.
Хрупкая зона (тесты поворота флейкают) — делать после P1.

Сделано: состояние и API взгляда (`aimGaze`, `releaseGaze`, `isGazeActive`,
`tickGaze`, `GAZE_STEP`) перенесены в `BaseSurvivorEntity`; хелпер проверяет
`instanceof BaseSurvivorEntity`. Ведение применяется в `BaseSurvivorEntity.tick()`
сразу после `super.tick()`, но только пока взгляд запрошен, поэтому собственные
повороты головы стража (`faceTarget`, `turnTowardsYaw`) не затрагиваются.
`BaseSurvivorNpcEntity` оставил только ограничение шага за тик (`limitHeadStep`).

### P5. `camp` (оценка 7 → 8) — **отложено**
`CampGenerator` (2000 строк) и `CampSitePlanner` (1539) разрезать по фазам:
планирование площадки / генерация модулей / размещение структур. Естественный шов
найден: деревья (`removeObstructingTrees` … `clearTreeBlock`, вместе с
`TreeDecision`/`TreeBlocks`/`Ownership`) и кромка с переходом рельефа
(`prepareEdges` … `isNaturalTerrain`) не вызывают друг друга и не зависят от
остального `CampGenerator`, кроме `Plan`. Отложено до слияния в `master`:
перенос ~1000 строк перед мержем даёт конфликты без выигрыша в поведении.

### P6. Тесты (оценка 8 → 9) — **флейк `head_turns_are_smooth` вылечен**
Причина рывка головы установлена трассировкой `setYHeadRot`: ванильный
`LookControl` доворачивает голову внутри `super.aiStep()`, `RandomLookAroundGoal`
выбирает курс случайно, `LookAtPlayerGoal` — сразу на игрока; шаги 43–150° за тик.
Ограничение на выходе `aiStep()` не помогло: голова двигалась ещё и в `tick()`
(`super.tick()` → `aiStep()`), то есть за пределами перехваченного участка.

Лечение: `BaseSurvivorNpcEntity.tick()` запоминает голову до `super.tick()` и
ограничивает итог тика шагом `GAZE_STEP = 10°` по yaw и pitch
(`limitHeadStep`). Работает для всех NPC, не только для фермера, и не зависит
от того, какой гол её двигал.

Проверка: 5 прогонов `runGameTestServer` подряд — 5 из 5 зелёных (28/28).

Регрессии P6: `gametest/NpcGazeGameTests` — голова идёт к точке и возвращается
шагом не больше 10° (рывок на ходу валит тест), ведение выключается само после
`releaseGaze`. Набор стал 30 тестов, 5 прогонов подряд зелёные.

Заодно выяснилось, почему флейкали сценарии постов: зомби, созданные для проверки,
не убирались и уходили гулять по миру — следующий сценарий ловил такого зомби как
цель, страж сходил с поста, и проверка падала. Теперь сценарий убирает своих мобов
при успехе (`succeedAndDiscard` в `GuardPostGameTests`).
Остальные пункты раздела (регрессионные GameTest на вынесенные слои P1/P2) — закрыты:
- `gametest/GuardianDiagnosticsGameTests` (5 сценариев) — счётчики выстрелов,
  попаданий и урона, счётчики боя, кольцо следа движения (порядок и предел
  `MOTION_TRAIL_TICKS`), сдвиг после удара, ограничители частоты логов
  (`NAV_RESET_LOG_COOLDOWN`, `JUMP_SOURCE_LOG_COOLDOWN`), сборка снимка по требованию.
- `gametest/NpcLookHelperGameTests` (3 сценария) — страж поворачивает голову на блок
  своим ведением взгляда (`aimGaze`, а не `LookControl`) и отпускает её; обычный моб
  идёт через `LookControl`; клетка под ногами считается видимой без разворота.
  Попутно выяснилось: у моба с `setNoAi(true)` ванильный `serverAiStep` не
  запускается вовсе, поэтому `LookControl` не тикает — в сценарии моб без `noAi`.

Заодно вылечены два флейка сценариев постов, вскрытых новыми тестами:
- `guard_leaves_blind_standoff_position` требовал «страж занял рубеж и сохранил
  цель», хотя цель сбрасывается через `NO_LINE_OF_SIGHT_TICKS` без обзора. Теперь
  укрытие ставится в клетку на линии «страж — зомби», а проверяется отсутствие
  удержания слепого рубежа (стоит на месте, имеет цель и не видит её).
- `guard_raises_weapon_at_target` опускание оружия проверяет только при отсутствии
  цели: чужой моб соседнего сценария — законная новая цель.

Набор стал 40 тестов, 3 прогона подряд зелёные.

## Порядок

P0 → P1 → P3 → P4 → (P2 по результату) → P5, P6.

Сильный рефакторинг (перекройка иерархии, новые абстракции поверх всего) не
планируется: P0+P1+P3+P4 дают основную часть эффекта при меньшем риске.

## Объёмы

S ≤ ~200 строк, M ~200–600, L > 600.
P1 — M (механический перенос), P2 — L, P3 — M, P4 — S–M, P5 — L.
