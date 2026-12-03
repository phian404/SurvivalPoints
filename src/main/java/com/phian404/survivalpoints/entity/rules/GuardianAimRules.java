package com.phian404.survivalpoints.entity.rules;

import com.phian404.survivalpoints.config.GuardianTuning;

/**
 * Решение «можно ли поднимать ствол» — чистое правило без обращения к миру.
 *
 * <p>Страж поднимает оружие к плечу, когда цель видна и попадает в окно
 * стрельбы. Это решение раньше жило внутри
 * {@code BaseGuardianEntity.updateWeaponRaised()} вместе с таймерами показа
 * оружия и вызовами TaCZ, поэтому проверить его можно было только в игре.
 * Здесь остались только входные признаки и ответ: какие таймеры двигать и
 * какие команды отправлять моду, решает сущность.
 *
 * <p>Порядок проверок важен и повторяет прежнее поведение: сначала «есть ли
 * чем стрелять и есть ли по кому», затем окно дистанции и обзор, и только
 * потом отход к первому рубежу. Отход отменяет подъём ствола, даже если окно
 * уже открылось: пока безопасная дистанция не занята, страж сначала пятится.
 */
public final class GuardianAimRules {

    /** Почему ствол поднят или опущен. Строки попадают в трассу без изменений. */
    public enum Reason {
        NOT_RANGED_WEAPON("not_ranged_weapon"),
        COMBAT_INACTIVE("combat_inactive"),
        MELEE_ACTIVE("melee_active"),
        NO_TARGET("no_target"),
        TARGET_DEAD("target_dead"),
        NOT_READY("not_ready"),
        OUT_OF_RANGE("out_of_range"),
        TOO_CLOSE("too_close"),
        NO_LINE_OF_SIGHT("no_line_of_sight"),
        RETREAT_TO_SAFE_DISTANCE("retreat_to_safe_distance"),
        NO_AMMO("no_ammo"),
        DRAW("draw"),
        DRAW_RUNNING("draw_running"),
        RELOAD_ACTIVE("reload_active"),
        NEEDS_RELOAD("needs_reload"),
        READY("ready");

        private final String wire;

        Reason(String wire) {
            this.wire = wire;
        }

        /** Текст причины для трассы. */
        public String wire() {
            return this.wire;
        }
    }

    /**
     * Результат правила.
     *
     * @param inWindow  боевой режим вообще применим (нужны дальнейшие шаги:
     *                  патроны, показ оружия, перезарядка)
     * @param raised    ствол можно поднимать прямо сейчас
     * @param reason    причина текущего состояния
     * @param maxRange  верхняя граница окна дистанции
     * @param minRange  нижняя граница окна дистанции
     */
    public record Window(boolean inWindow, boolean raised, Reason reason,
                         double maxRange, double minRange) {
    }

    private GuardianAimRules() {
    }

    /**
     * Оценить окно прицела.
     *
     * <p>У оружия TaCZ окно шире, чем у арбалета: им достают и на подходе, и
     * вплотную, когда страж пятится от крипера. Границы берутся из
     * {@link GuardianTuning}.
     *
     * @param gun             в руке оружие TaCZ
     * @param crossbow        в руке арбалет
     * @param combat          активен боевой гол
     * @param melee           активен ближний бой
     * @param panicking       страж в панике (ближний бой не отменяет стрельбу)
     * @param hasTarget       цель выбрана
     * @param targetAlive     цель жива
     * @param distance        расстояние до цели (имеет смысл только при цели)
     * @param visible         цель в прямой видимости
     * @param retreating      идёт отход
     * @param standoffReached первый рубеж уже занят
     * @return решение по окну
     */
    public static Window window(boolean gun, boolean crossbow, boolean combat, boolean melee,
                                boolean panicking, boolean hasTarget, boolean targetAlive,
                                double distance, boolean visible, boolean retreating,
                                boolean standoffReached) {
        boolean armed = gun || crossbow;
        double maxRange = gun ? GuardianTuning.GUN_FIRE_MAX_DISTANCE
                : GuardianTuning.FIRE_MAX_DISTANCE;
        double minRange = gun ? GuardianTuning.GUN_FIRE_MIN_DISTANCE
                : GuardianTuning.FIRE_MIN_DISTANCE;

        if (!armed) {
            return new Window(false, false, Reason.NOT_RANGED_WEAPON, maxRange, minRange);
        }
        if (!combat) {
            return new Window(false, false, Reason.COMBAT_INACTIVE, maxRange, minRange);
        }
        if (melee && !panicking) {
            return new Window(false, false, Reason.MELEE_ACTIVE, maxRange, minRange);
        }
        if (!hasTarget) {
            return new Window(false, false, Reason.NO_TARGET, maxRange, minRange);
        }
        if (!targetAlive) {
            return new Window(false, false, Reason.TARGET_DEAD, maxRange, minRange);
        }

        Reason reason;
        boolean raised;
        if (distance > maxRange) {
            reason = Reason.OUT_OF_RANGE;
            raised = false;
        } else if (distance < minRange) {
            reason = Reason.TOO_CLOSE;
            raised = false;
        } else if (!visible) {
            reason = Reason.NO_LINE_OF_SIGHT;
            raised = false;
        } else {
            reason = Reason.READY;
            raised = true;
        }

        if (raised && retreating && !standoffReached) {
            return new Window(true, false, Reason.RETREAT_TO_SAFE_DISTANCE, maxRange, minRange);
        }
        return new Window(true, raised, reason, maxRange, minRange);
    }

    /** Сколько тиков страж ждёт команду показа оружия, прежде чем сдаться. */
    public static final int DRAW_WAIT_LIMIT = 40;

    /** Сколько тиков ждём анимацию показа оружия внутри TaCZ. */
    public static final int DRAW_ANIM_LIMIT = 20;

    /** Стадия обработки оружия в текущем тике. */
    public enum Stage {
        /** Патронов нет ни в магазине, ни в патроннике, ни в инвентаре. */
        NO_AMMO,
        /** Сначала показываем оружие: TaCZ снимает aim и роняет руки. */
        DRAW,
        /** Ждём анимацию показа, ствол в это время опущен. */
        DRAW_RUNNING,
        /** Ничего не ждём: стойка по решению окна, дальше — перезарядка. */
        STEADY
    }

    /**
     * Результат правила стадий.
     *
     * @param stage  что делать со счётчиками и командами TaCZ
     * @param raised ствол можно поднимать прямо сейчас
     * @param trace  причина для трассы; {@code null} — оставить причину окна
     */
    public record StageDecision(Stage stage, boolean raised, Reason trace) {
    }

    /**
     * Выбрать стадию обработки оружия.
     *
     * <p>Порядок повторяет прежние ветки {@code updateWeaponRaised()}: пустой
     * ствол отменяет всё, затем показ, затем анимация показа, и только потом
     * перезарядка. Перезарядка не снимает стойку — она лишь перебивает строку
     * трассы, поэтому {@link Reason#RELOAD_ACTIVE} возвращается и на стадиях
     * {@link Stage#DRAW} и {@link Stage#DRAW_RUNNING}, где ствол опущен.
     *
     * <p>Правило ничего не меняет и не трогает TaCZ: счётчики ведёт сущность.
     *
     * @param hasAmmo       есть чем стрелять (магазин, патронник или инвентарь)
     * @param drawn         TaCZ уже показал оружие
     * @param drawing       TaCZ проигрывает анимацию показа
     * @param reloadActive  идёт перезарядка
     * @param raised        окно прицела разрешает подъём ствола
     * @param drawWait      сколько тиков уже ждём команду показа
     * @param drawAnimTicks сколько тиков уже ждём анимацию показа
     * @return решение по стадии
     */
    public static StageDecision stage(boolean hasAmmo, boolean drawn, boolean drawing,
                                      boolean reloadActive, boolean raised,
                                      int drawWait, int drawAnimTicks) {
        if (!hasAmmo) {
            return new StageDecision(Stage.NO_AMMO, false, Reason.NO_AMMO);
        }
        if (raised && !drawn && drawWait < DRAW_WAIT_LIMIT) {
            return new StageDecision(Stage.DRAW, false,
                    reloadActive ? Reason.RELOAD_ACTIVE : Reason.DRAW);
        }
        if (raised && drawing && drawAnimTicks < DRAW_ANIM_LIMIT) {
            return new StageDecision(Stage.DRAW_RUNNING, false,
                    reloadActive ? Reason.RELOAD_ACTIVE : Reason.DRAW_RUNNING);
        }
        if (reloadActive) {
            return new StageDecision(Stage.STEADY, raised, Reason.RELOAD_ACTIVE);
        }
        return new StageDecision(Stage.STEADY, raised, raised ? Reason.READY : null);
    }

    /**
     * Следующее значение таймера боевой позы.
     *
     * <p>Таймер только продлевает позу после потери окна: пока окно разрешает
     * подъём, он держится на полной задержке, а после него убывает. Без оружия
     * поза не занимается вовсе.
     *
     * @param ticks          текущее значение
     * @param armed          в руке оружие или арбалет
     * @param raised         окно прицела разрешает подъём сейчас
     * @param exitDelayTicks с какой задержки начинать после подъёма
     * @return новое значение, не меньше нуля
     */
    public static int nextCombatPoseGraceTicks(int ticks, boolean armed, boolean raised,
                                               int exitDelayTicks) {
        if (!armed) {
            return 0;
        }
        if (raised) {
            return exitDelayTicks;
        }
        return Math.max(0, ticks - 1);
    }

    /**
     * Следующее значение счётчика прицела.
     *
     * <p>Счётчик растёт только когда ствол поднят и не занят перезарядкой:
     * столько тиков страж держит прицел до выстрела. Любое из условий
     * сбрасывает его в ноль, иначе выстрел уходил бы сразу после перезарядки.
     *
     * @param ticks       текущее значение
     * @param gun         в руке оружие TaCZ
     * @param raised      окно прицела разрешает подъём
     * @param reloading   идёт перезарядка
     * @param needsReload магазин пуст, но патроны есть
     * @param settleTicks сколько тиков нужно держать прицел
     * @return новое значение в пределах {@code [0, settleTicks]}
     */
    public static int nextAimTicks(int ticks, boolean gun, boolean raised, boolean reloading,
                                   boolean needsReload, int settleTicks) {
        return gun && raised && !reloading && !needsReload
                ? Math.min(ticks + 1, settleTicks)
                : 0;
    }

    /**
     * Пора ли переслать TaCZ команду aim.
     *
     * <p>Одного локального флага мало: он может разойтись с модом, потому что
     * TaCZ сам снимает aim при перезарядке и досылании. Сверку с фактическим
     * состоянием делаем только когда мод не занят операцией — иначе команда
     * спамила бы его посреди анимации.
     *
     * @param localAiming что сущность уже отправила в прошлый раз
     * @param poseRaised  какой позы требует окно прицела с задержкой
     * @param reloading   TaCZ перезаряжается
     * @param bolting     TaCZ досылает патрон
     * @param drawing     TaCZ показывает оружие
     * @param taczAiming  фактическое состояние aim в TaCZ
     * @return {@code true} — отправить команду и запомнить {@code poseRaised}
     */
    public static boolean needsAimSync(boolean localAiming, boolean poseRaised,
                                       boolean reloading, boolean bolting, boolean drawing,
                                       boolean taczAiming) {
        return localAiming != poseRaised
                || (!reloading && !bolting && !drawing && taczAiming != poseRaised);
    }

    /**
     * Следующее значение гистерезиса визуального разворота.
     *
     * <p>Флаг нужен только у оружия TACZ и только пока боевой гол активен:
     * он держит визуальный разворот на время, пока мод доигрывает позу
     * прицеливания, и не даёт GoalSelector погасить её на один тик.
     *
     * @param ticks            текущее значение
     * @param hasLiveTarget    цель есть и жива
     * @param gunInHand        в руке оружие TACZ
     * @param combatGoalActive боевой гол активен
     * @param weaponRaised     поза «оружие поднято» сейчас действует
     * @param holdTicks        сколько тиков держать
     * @return новое значение, не меньше нуля
     */
    public static int nextFacingGraceTicks(int ticks, boolean hasLiveTarget, boolean gunInHand,
                                           boolean combatGoalActive, boolean weaponRaised,
                                           int holdTicks) {
        if (!hasLiveTarget || !gunInHand) {
            return 0;
        }
        if (combatGoalActive && weaponRaised) {
            return holdTicks;
        }
        return Math.max(0, ticks - 1);
    }

    /**
     * Должен ли страж визуально быть развёрнут к цели.
     *
     * <p>Пока боевой гол активен или есть точка сбора, разворот держится по
     * цели. После боя остаётся только гистерезис выхода из позы: он не
     * удерживает цель, а лишь не даёт фигуре дёрнуться в последний момент.
     *
     * @param hasLiveTarget       цель есть и жива
     * @param combatGoalActive    боевой гол активен
     * @param hasRallyPoint       есть точка сбора
     * @param rangedWeapon        в руке оружие или арбалет
     * @param gunInHand           в руке именно оружие TACZ
     * @param poseGraceTicks      остаток гистерезиса боевой позы
     * @param gunFacingGraceTicks остаток гистерезиса разворота
     * @return {@code true} — развернуться к цели
     */
    public static boolean shouldFaceTarget(boolean hasLiveTarget, boolean combatGoalActive,
                                           boolean hasRallyPoint, boolean rangedWeapon,
                                           boolean gunInHand, int poseGraceTicks,
                                           int gunFacingGraceTicks) {
        if (hasLiveTarget && (combatGoalActive || hasRallyPoint)) {
            return true;
        }
        return rangedWeapon && (poseGraceTicks > 0
                || (hasLiveTarget && gunInHand && gunFacingGraceTicks > 0));
    }

    /**
     * Итог тика сторожа флага еды.
     *
     * @param pulse   остаток пульса
     * @param expired гол не подтвердил флаг — есть пора снимать
     */
    public record EatPulse(int pulse, boolean expired) {
    }

    /**
     * Новое значение пульса флага еды и пора ли снимать сам флаг.
     *
     * <p>Гол еды обязан продлевать пульс каждый свой тик. Если подтверждения
     * нет — гол оборван без {@code stop()} (выгрузка чанка, выход игрока,
     * перезагрузка), и флаг еды гаснет сам.
     *
     * <p>Снятие происходит на следующем тике после нуля, а не вместе с ним:
     * так гол успевает продлить пульс, не теряя последний тик.
     *
     * @param pulse        остаток пульса
     * @param eating       флаг еды сейчас поднят
     * @param timeoutTicks полная длительность пульса
     * @return пульс после тика и признак истечения; при снятом флаге — {@code (0, false)}
     */
    public static EatPulse nextEatPulse(int pulse, boolean eating, int timeoutTicks) {
        if (!eating) {
            return new EatPulse(0, false);
        }
        if (pulse > 0) {
            return new EatPulse(pulse - 1, false);
        }
        return new EatPulse(0, true);
    }
}
