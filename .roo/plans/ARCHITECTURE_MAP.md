# Карта подсистем SurvivalPoints

Для навигации по коду: кто владеет механикой, точка входа, как проверить.
Структура пакетов и слои — в `.roo/plans/ARCHITECTURE_REFACTOR.md` и
`ARCHITECTURE_MAP_PLAN.md`.

## Подсистемы

| Подсистема | Пакет | Владелец логики | Точка входа | Проверка |
|---|---|---|---|---|
| Страж (боевой NPC) | `entity`, `entity/ai` | `BaseGuardianEntity` + голы в `entity/ai` | `GuardianRangedAttackGoal`, `GuardianRetreatGoal` | `gametest/GuardPostGameTests`, `GuardianRetreatOutcomeGameTests` |
| Мирный NPC | `entity`, `entity/ai/task` | `BaseSurvivorNpcEntity` + `NpcTaskController` | `NpcTaskController.pickForType` | `gametest/NpcGazeGameTests` |
| Оружие NPC (TaCZ) | `entity/ai/NpcGuns` (сервер), `client/gunmodel` (рендер) | `NpcGuns` — серверные состояния; `client/*` — позы и звук | `NpcGuns.setAiming/isAiming/…` | GameTest стрельбы; в игре — бой с TaCZ-оружием |
| Диагностика стража | `entity/GuardianDiagnostics`, `debug` | `GuardianDiagnostics` — счётчики и снимки | `BaseGuardianEntity.diagnostics()` | `gametest/GuardianDiagnosticsGameTests` |
| Лагерь: структура | `camp` | `CampRecord` — состояние, `CampManager` — жизненный цикл | `CampManager` | GameTest `camp`-сценарии |
| Лагерь: генерация | `camp/CampGenerator`, `CampSitePlanner` | `CampGenerator` (постановка блоков), `CampSitePlanner` (выбор площадки) | `CampGenerator.prepareTerrain` | в игре — генерация лагеря |
| Расписание лагеря | `camp`, `entity/ai` | `CampManager` хранит расписание, голы его читают | `CampManager.getSchedule*` | GameTest расписания постов |
| Блоки ограждений | `camp/block/fence`, `init` | `StackedSectionBlock` и подклассы | `ModBlocks` | в игре — установка/стекование |
| Рендер NPC | `client/model`, `client/render` | `GuardianModel` (позы боя), рендереры в `render` | `ModEntityRenderers` (подписки) | в игре — бой/перезарядка/прицел |

## Инварианты границ (нарушение — регрессия архитектуры)

1. **`camp` не импортирует `entity.ai`.** Голы сами ходят в `camp`
   (`CampManager`, `CampRecord`) — это их данные. Обратное направление
   запрещено: лагерь не знает про ИИ. Исключение — `CampFarmManager` и
   `CampPopulation`: они экипируют и заселяют сущностей, это их работа.
2. **`entity` не импортирует `debug`.** Диагностические данные сущность
   отдаёт через `GuardianDiagnostics`; утилиты `debug` получают её
   параметрами. Цикл `entity <-> debug` не должен возвращаться.
3. **`com.tacz.*` только в `entity/ai/NpcGuns` (сервер) и `client/*`
   (рендер/звук).** Новый серверный код работает с TaCZ через `NpcGuns`,
   не импортируя TaCZ напрямую.
4. **Коллекции `CampRecord` наружу — только read-only.** Мутации — через
   методы записи (`addPost`, `setModuleSlot`, `replacePois`,
   `assignGuardian`, `addResident`).
5. **Регистрация — только в `init`.** `ModBlocks` — блоки, `ModItems` —
   предметы и яйца призыва, `ModBlockEntities` — блок-сущности.
   `ModEntities` не зависит от `ModBlocks`.
6. **Модели — `client/model`, рендереры — `client/render`, подписки —
   `ModEntityRenderers`.** Никакой логики поз в подписках.

## Крупные файлы и их статус

- `BaseGuardianEntity` (2717) — резать не планируем: боевой и двигательный
  блоки неотделимы от состояния сущности (решение по P2).
- `CampGenerator` (2000) — разрезать после покрытия GameTest генерации
  (см. `ARCHITECTURE_REFACTOR.md`, этап 3 отложен).
- `GuardianDiagnostics` (742) — самодостаточен, форматирование — в `debug`.
