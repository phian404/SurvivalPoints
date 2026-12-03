# Карта подсистем SurvivalPoints

Для навигации по коду: кто владеет механикой, точка входа, как проверить.
Структура пакетов и слои — в `.roo/plans/ARCHITECTURE_REFACTOR.md` и
`ARCHITECTURE_MAP_PLAN.md`.

## Подсистемы

| Подсистема | Пакет | Владелец логики | Точка входа | Проверка |
|---|---|---|---|---|
| Страж (боевой NPC) | `entity`, `entity/ai` | `BaseGuardianEntity` + голы в `entity/ai` | `GuardianRangedAttackGoal`, `GuardianRetreatGoal` | `gametest/GuardPostGameTests`, `GuardianRetreatOutcomeGameTests` |
| Мирный NPC | `entity`, `entity/ai/task` | `BaseSurvivorNpcEntity` + `NpcTaskController` | `NpcTaskController.pickForType` | `gametest/NpcGazeGameTests` |
| Оружие NPC (TaCZ) | `compat/tacz` (сервер), `client/gunmodel` (рендер) | `GunInterop` — фасад мода, `ShootOutcome` — собственный ответ; правила — `entity/ai/NpcGuns` | `NpcGuns.fire/isAiming/isReloading` | GameTest стрельбы; в игре — бой с TaCZ-оружием |
| Диагностика стража | `entity/GuardianDiagnostics`, `entity/GuardianHangDetector`, `entity/GuardianSnapshot` | `GuardianDiagnostics` — счётчики, `GuardianSnapshot` — форматирование | `BaseGuardianEntity.diagnostics()` | `gametest/GuardianDiagnosticsGameTests` |
| Инфраструктура диагностики | `debug` | `GuardianTrace` (лог/чат), `PerfDiagnostics` (нагрузка) | `PerfDiagnostics.onTickStart/onGuardianHurt` | `/sp_perf` в игре |
| Лагерь: структура | `camp` | `CampRecord` — состояние, `CampManager` — жизненный цикл | `CampManager` | GameTest `camp`-сценарии |
| Лагерь: генерация | `camp/CampGenerator`, `CampSitePlanner` | `CampGenerator` (постановка блоков), `CampSitePlanner` (выбор площадки) | `CampGenerator.prepareTerrain` | в игре — генерация лагеря |
| Расписание лагеря | `camp`, `entity/ai` | `CampManager` хранит расписание, голы его читают | `CampManager.getSchedule*` | GameTest расписания постов |
| События мира | `event` | `ModEntityEvents` — урон, цели, кэш стражей | `getGuardians(Level)` | GameTest боя |
| Блоки ограждений | `camp/block/fence`, `init` | `StackedSectionBlock` и подклассы | `ModBlocks` | в игре — установка/стекование |
| Рендер NPC | `client/model`, `client/render` | `GuardianModel` (позы боя), рендереры в `render` | `ModEntityRenderers` (подписки) | в игре — бой/перезарядка/прицел |

## Инварианты границ (нарушение — регрессия архитектуры)

1. **`camp` не импортирует `entity.ai`.** Голы сами ходят в `camp`
   (`CampManager`, `CampRecord`) — это их данные. Обратное направление
   запрещено: лагерь не знает про ИИ. Исключения: `CampManager` (задачи NPC
   через `NpcTaskController`), `CampFarmManager`, `CampPopulation` — они
   работают с сущностями, это их задача.
2. **`debug` не знает геймплей.** Он не импортирует ни `entity`, ни
   `event`, ни `init`: `GuardianTrace` и `PerfDiagnostics` не зависят от
   сущностей и событий мира. Данные им передают параметрами, число стражей —
   через `PerfDiagnostics.setGuardianCounter` (подключает `event`).
   Единственная проектная зависимость — константа `SurvivalPointsMod.MOD_ID`
   для подписки на шину. Направление всегда
   `entity`/`event`/`client`/`command` → `debug`, обратного нет.
3. **`com.tacz.*` — только в `compat/tacz` и пяти клиентских адаптерах.**
   Новый серверный код работает через `GunInterop`, наружу выходит собственный
   `ShootOutcome`; сырой `ShootResult` не покидает пакет `compat`. Каждый метод
   фасада начинается с проверки `GunInterop.isLoaded()` — без мода классы TaCZ
   не загружаются. На клиенте мод знают ровно пять файлов-адаптеров:
   `NpcGunModels`, `NpcReloadClientEvents`, `TaCZAimInterpolation`,
   `NativeGunAimPose`, `TaCZAimPose`. Остальной код клиента получает нейтральные
   значения (`NpcGuns.isGun`, `NpcReloadAnimation.Phase`), поэтому типы TaCZ
   не попадают в API анимации и поз: смена версии мода не выходит за адаптеры.

4. **Коллекции `CampRecord` наружу — только read-only**, включая
   `getRelations()`. Мутации — методами записи (`addPost`, `setModuleSlot`,
   `replacePois`, `assignGuardian`, `addResident`, `setRelation`). Защита
   поверхностная: элементы (`CampPost`, `CampModuleSlot`) мутабельны.
5. **Регистрация — только в `init`.** `ModBlocks` — блоки, `ModItems` —
   предметы и яйца призыва, `ModBlockEntities` — блок-сущности.
   `ModEntities` не зависит от `ModBlocks`.
6. **Модели — `client/model`, рендереры — `client/render`, подписки —
   `ModEntityRenderers`.** Никакой логики поз в подписках.

## Как проверить инварианты

```sh
# 1. camp -> entity.ai: должны остаться только объявленные исключения
grep -rn "survivalpoints.entity.ai" src/main/java/com/phian404/survivalpoints/camp/ \
  | cut -d: -f1 | sort -u
# ожидается ровно: CampManager.java, CampFarmManager.java (+ CampPopulation, если он зовёт ИИ)

# 2. debug не знает геймплей: допустим только MOD_ID
grep -rn "^import com.phian404" src/main/java/com/phian404/survivalpoints/debug/ \
  | grep -v "SurvivalPointsMod"
# вывод должен быть пустым

# 3. TaCZ: только compat/tacz и пять клиентских адаптеров; в entity/* и entity/ai/* — ни одного
grep -rn "^import com\.tacz" src/main/java | cut -d: -f1 | sort -u
# ожидаются TaCzRaw.java плюс пять клиентских адаптеров:
# client/NativeGunAimPose, NpcGunModels, NpcReloadClientEvents,
# TaCZAimInterpolation, TaCZAimPose

# 4. Коллекции CampRecord: ни одна мутация не идёт через геттер
# (gametest исключён: контрактный тест дергает геттеры намеренно)
grep -rnE "\.(getPosts|getPois|getResidents|getGuardianPosts|getModuleSlots|getRelations)\(\)\s*\.\s*(add|remove|clear|put)" src/main/java | grep -v "/gametest/"
# вывод должен быть пустым
```

Инварианты TaCZ проверяет ещё и компилятор: `TaCzRaw.toOutcome` перечисляет все
варианты `ShootResult` без `default`, поэтому новый или переименованный вариант
мода ломает сборку вместо тихой смены поведения стрельбы.

## Крупные файлы и их статус

- `BaseGuardianEntity` (2717) — резать не планируем: боевой и двигательный
  блоки неотделимы от состояния сущности (решение по P2).
- `CampGenerator` (2000) — разрезать после покрытия GameTest генерации
  (см. `ARCHITECTURE_REFACTOR.md`, этап 3 отложен).
- `GuardianDiagnostics` (742) — самодостаточен; форматирование вынесено в
  `entity/GuardianSnapshot`, чтобы `debug` не зависел от сущности.
