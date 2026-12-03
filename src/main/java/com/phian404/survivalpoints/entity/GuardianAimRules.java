package com.phian404.survivalpoints.entity;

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
}
