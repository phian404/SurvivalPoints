package com.phian404.survivalpoints.entity.rules;

import com.phian404.survivalpoints.config.GuardianTuning;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Окно прицела: что именно мешает поднять ствол и когда он поднимается.
 *
 * <p>Правило чистое, поэтому проверяются сами причины: без оружия, вне боя,
 * при живом ближнем бое, без цели, вне окна дистанции, без обзора, во время
 * отхода. Успешный подъём и границы окна — отдельными тестами.
 */
class GuardianAimRulesTest {

    private static GuardianAimRules.Window window(boolean gun, boolean crossbow, boolean combat,
                                                  boolean melee, boolean panicking,
                                                  boolean hasTarget, boolean alive,
                                                  double distance, boolean visible,
                                                  boolean retreating, boolean standoff) {
        return GuardianAimRules.window(gun, crossbow, combat, melee, panicking,
                hasTarget, alive, distance, visible, retreating, standoff);
    }

    @Test
    void without_ranged_weapon_gun_stays_down() {
        GuardianAimRules.Window result = window(false, false, true, false, false,
                true, true, 5.0D, true, false, true);
        assertFalse(result.inWindow(), "без оружия боевой режим не включается");
        assertFalse(result.raised());
        assertEquals(GuardianAimRules.Reason.NOT_RANGED_WEAPON, result.reason());
    }

    @Test
    void combat_goal_off_lowers_weapon() {
        GuardianAimRules.Window result = window(true, false, false, false, false,
                true, true, 5.0D, true, false, true);
        assertFalse(result.inWindow());
        assertEquals(GuardianAimRules.Reason.COMBAT_INACTIVE, result.reason());
    }

    @Test
    void melee_blocks_aim_until_panic() {
        GuardianAimRules.Window melee = window(true, false, true, true, false,
                true, true, 5.0D, true, false, true);
        assertEquals(GuardianAimRules.Reason.MELEE_ACTIVE, melee.reason(),
                "ближний бой без паники отменяет прицел");

        GuardianAimRules.Window panic = window(true, false, true, true, true,
                true, true, 5.0D, true, false, true);
        assertTrue(panic.inWindow(), "в панике стрельба доступна даже в ближнем бою");
        assertTrue(panic.raised());
        assertEquals(GuardianAimRules.Reason.READY, panic.reason());
    }

    @Test
    void no_target_or_dead_target_lowers_weapon() {
        assertEquals(GuardianAimRules.Reason.NO_TARGET,
                window(true, false, true, false, false, false, false, 0.0D, false,
                        false, true).reason());
        assertEquals(GuardianAimRules.Reason.TARGET_DEAD,
                window(true, false, true, false, false, true, false, 5.0D, true,
                        false, true).reason());
    }

    @Test
    void distance_window_uses_gun_or_crossbow_numbers() {
        double gunMax = GuardianTuning.GUN_FIRE_MAX_DISTANCE;
        double crossbowMax = GuardianTuning.FIRE_MAX_DISTANCE;

        GuardianAimRules.Window gun = window(true, false, true, false, false,
                true, true, gunMax + 0.5D, true, false, true);
        assertEquals(GuardianAimRules.Reason.OUT_OF_RANGE, gun.reason());
        assertEquals(gunMax, gun.maxRange(), 1.0E-6D, "граница окна берётся из тюнинга");

        GuardianAimRules.Window crossbow = window(false, true, true, false, false,
                true, true, crossbowMax + 0.5D, true, false, true);
        assertEquals(GuardianAimRules.Reason.OUT_OF_RANGE, crossbow.reason());
        assertEquals(crossbowMax, crossbow.maxRange(), 1.0E-6D);
    }

    @Test
    void too_close_and_no_sight_keep_weapon_down() {
        assertEquals(GuardianAimRules.Reason.TOO_CLOSE,
                window(true, false, true, false, false, true, true,
                        GuardianTuning.GUN_FIRE_MIN_DISTANCE - 0.5D, true, false, true).reason());
        assertEquals(GuardianAimRules.Reason.NO_LINE_OF_SIGHT,
                window(true, false, true, false, false, true, true, 5.0D, false,
                        false, true).reason());
    }

    @Test
    void retreat_before_standoff_cancels_raised_weapon() {
        GuardianAimRules.Window retreating = window(true, false, true, false, false,
                true, true, 5.0D, true, true, false);
        assertTrue(retreating.inWindow(), "боевой режим остаётся применимым");
        assertFalse(retreating.raised());
        assertEquals(GuardianAimRules.Reason.RETREAT_TO_SAFE_DISTANCE, retreating.reason());

        GuardianAimRules.Window standing = window(true, false, true, false, false,
                true, true, 5.0D, true, true, true);
        assertTrue(standing.raised(), "на первом рубеже отход уже не мешает прицелу");
        assertEquals(GuardianAimRules.Reason.READY, standing.reason());
    }

    @Test
    void ready_only_inside_window_with_sight() {
        GuardianAimRules.Window result = window(true, false, true, false, false,
                true, true, 8.0D, true, false, true);
        assertTrue(result.raised());
        assertEquals(GuardianAimRules.Reason.READY, result.reason());
        assertEquals("ready", result.reason().wire(), "трасса печатает прежнюю строку");
    }

    private static GuardianAimRules.StageDecision stage(boolean hasAmmo, boolean drawn,
                                                        boolean drawing, boolean reloadActive,
                                                        boolean raised, int drawWait,
                                                        int drawAnimTicks) {
        return GuardianAimRules.stage(hasAmmo, drawn, drawing, reloadActive, raised,
                drawWait, drawAnimTicks);
    }

    @Test
    void no_ammo_wins_over_draw_and_reload() {
        GuardianAimRules.StageDecision result = stage(false, false, false, true, true, 0, 0);
        assertEquals(GuardianAimRules.Stage.NO_AMMO, result.stage(), "пустой ствол отменяет всё");
        assertFalse(result.raised());
        assertEquals(GuardianAimRules.Reason.NO_AMMO, result.trace());
        assertEquals("no_ammo", result.trace().wire(), "трасса печатает прежнюю строку");
    }

    @Test
    void draw_stage_waits_until_limit_then_steadies() {
        for (int ticks = 0; ticks < GuardianAimRules.DRAW_WAIT_LIMIT; ticks++) {
            GuardianAimRules.StageDecision result = stage(true, false, false, false, true, ticks, 0);
            assertEquals(GuardianAimRules.Stage.DRAW, result.stage(), "показ на тике " + ticks);
            assertFalse(result.raised(), "пока оружие не показано, стойка не занимается");
            assertEquals(GuardianAimRules.Reason.DRAW, result.trace());
        }

        GuardianAimRules.StageDecision exhausted = stage(true, false, false, false, true,
                GuardianAimRules.DRAW_WAIT_LIMIT, 0);
        assertEquals(GuardianAimRules.Stage.STEADY, exhausted.stage(),
                "на пределе ожидания показ больше не ждём");
        assertTrue(exhausted.raised(), "окно прицела остаётся в силе");
        assertEquals(GuardianAimRules.Reason.READY, exhausted.trace());
    }

    @Test
    void draw_running_stage_waits_until_limit_then_steadies() {
        for (int ticks = 0; ticks < GuardianAimRules.DRAW_ANIM_LIMIT; ticks++) {
            GuardianAimRules.StageDecision result = stage(true, true, true, false, true, 0, ticks);
            assertEquals(GuardianAimRules.Stage.DRAW_RUNNING, result.stage(),
                    "анимация показа на тике " + ticks);
            assertFalse(result.raised());
            assertEquals(GuardianAimRules.Reason.DRAW_RUNNING, result.trace());
        }

        GuardianAimRules.StageDecision exhausted = stage(true, true, true, false, true, 0,
                GuardianAimRules.DRAW_ANIM_LIMIT);
        assertEquals(GuardianAimRules.Stage.STEADY, exhausted.stage(),
                "зависший счётчик TaCZ не запрещает прицел навсегда");
        assertTrue(exhausted.raised());
    }

    @Test
    void draw_takes_priority_over_draw_running() {
        GuardianAimRules.StageDecision result = stage(true, false, true, false, true, 0, 0);
        assertEquals(GuardianAimRules.Stage.DRAW, result.stage(),
                "показ оружия идёт раньше анимации показа");
        assertEquals(GuardianAimRules.Reason.DRAW, result.trace());
    }

    @Test
    void reload_keeps_the_stance_raised() {
        GuardianAimRules.StageDecision result = stage(true, true, false, true, true, 0, 0);
        assertEquals(GuardianAimRules.Stage.STEADY, result.stage(), "перезарядка — не отдельная стадия");
        assertTrue(result.raised(), "перезарядка не снимает визуальную стойку");
        assertEquals(GuardianAimRules.Reason.RELOAD_ACTIVE, result.trace());
        assertEquals("reload_active", result.trace().wire());
    }

    @Test
    void reload_trace_wins_on_draw_stages() {
        assertEquals(GuardianAimRules.Reason.RELOAD_ACTIVE,
                stage(true, false, false, true, true, 0, 0).trace(),
                "перезарядка перебивает строку показа");
        assertEquals(GuardianAimRules.Reason.RELOAD_ACTIVE,
                stage(true, true, true, true, true, 0, 0).trace(),
                "перезарядка перебивает строку анимации показа");
    }

    @Test
    void steady_without_reload_keeps_window_reason_when_lowered() {
        GuardianAimRules.StageDecision raised = stage(true, true, false, false, true, 0, 0);
        assertEquals(GuardianAimRules.Stage.STEADY, raised.stage());
        assertEquals(GuardianAimRules.Reason.READY, raised.trace());

        GuardianAimRules.StageDecision lowered = stage(true, true, false, false, false, 0, 0);
        assertEquals(GuardianAimRules.Stage.STEADY, lowered.stage());
        assertFalse(lowered.raised());
        assertNull(lowered.trace(), "опущенный ствол сохраняет причину окна");
    }

    @Test
    void stage_limits_match_the_timings_used_before() {
        assertEquals(40, GuardianAimRules.DRAW_WAIT_LIMIT);
        assertEquals(20, GuardianAimRules.DRAW_ANIM_LIMIT);
    }

    @Test
    void pose_grace_holds_while_raised_and_ticks_down_after() {
        assertEquals(0, GuardianAimRules.nextCombatPoseGraceTicks(5, false, true, 10),
                "голыми руками поза не занимается");
        assertEquals(10, GuardianAimRules.nextCombatPoseGraceTicks(3, true, true, 10),
                "пока окно разрешает подъём, таймер держится на полной задержке");
        assertEquals(4, GuardianAimRules.nextCombatPoseGraceTicks(5, true, false, 10),
                "после окна таймер убывает на тик");
        assertEquals(0, GuardianAimRules.nextCombatPoseGraceTicks(0, true, false, 10),
                "ниже нуля не уходит");
    }

    @Test
    void aim_counter_grows_only_while_steady() {
        assertEquals(1, GuardianAimRules.nextAimTicks(0, true, true, false, false, 20));
        assertEquals(20, GuardianAimRules.nextAimTicks(20, true, true, false, false, 20),
                "выше предела не растёт");
        assertEquals(0, GuardianAimRules.nextAimTicks(7, true, true, true, false, 20),
                "перезарядка сбрасывает прицел");
        assertEquals(0, GuardianAimRules.nextAimTicks(7, true, true, false, true, 20),
                "пустой магазин сбрасывает прицел");
        assertEquals(0, GuardianAimRules.nextAimTicks(7, true, false, false, false, 20),
                "опущенный ствол сбрасывает прицел");
        assertEquals(0, GuardianAimRules.nextAimTicks(7, false, true, false, false, 20),
                "не оружие — прицел не копится");
    }

    @Test
    void facing_grace_is_held_while_raised_and_released_without_target() {
        assertEquals(5, GuardianAimRules.nextFacingGraceTicks(2, true, true, true, true, 5));
        assertEquals(0, GuardianAimRules.nextFacingGraceTicks(5, false, true, true, true, 5),
                "без живой цели гистерезис снимается");
        assertEquals(0, GuardianAimRules.nextFacingGraceTicks(5, true, false, true, true, 5),
                "без оружия TACZ гистерезис не нужен");
        assertEquals(3, GuardianAimRules.nextFacingGraceTicks(4, true, true, false, false, 5),
                "вне подъёма убывает");
        assertEquals(0, GuardianAimRules.nextFacingGraceTicks(0, true, true, false, false, 5),
                "ниже нуля не уходит");
    }

    @Test
    void facing_follows_live_target_and_grace_only() {
        assertTrue(GuardianAimRules.shouldFaceTarget(true, true, false, true, true, 0, 0),
                "боевой гол — разворот по цели");
        assertTrue(GuardianAimRules.shouldFaceTarget(true, false, true, true, true, 0, 0),
                "точка сбора тоже держит разворот");
        assertFalse(GuardianAimRules.shouldFaceTarget(false, false, false, true, true, 0, 0),
                "цели нет и гистерезиса нет — не разворачиваемся");
        assertTrue(GuardianAimRules.shouldFaceTarget(false, false, false, true, true, 4, 0),
                "гистерезис боевой позы ещё держит разворот");
        assertTrue(GuardianAimRules.shouldFaceTarget(true, false, false, true, true, 0, 3),
                "гистерезис TACZ держит разворот при живой цели");
        assertFalse(GuardianAimRules.shouldFaceTarget(true, false, false, false, false, 7, 7),
                "без оружия в руке разворот не нужен");
    }

    @Test
    void eat_watchdog_expires_one_tick_after_zero() {
        assertEquals(19, GuardianAimRules.nextEatPulse(20, true, 20).pulse());
        assertFalse(GuardianAimRules.nextEatPulse(20, true, 20).expired(),
                "пульс держится, пока гол продлевает флаг");
        assertFalse(GuardianAimRules.nextEatPulse(1, true, 20).expired());
        assertEquals(0, GuardianAimRules.nextEatPulse(1, true, 20).pulse());
        assertTrue(GuardianAimRules.nextEatPulse(0, true, 20).expired(),
                "нуль без продления — флаг снимается");
        assertEquals(0, GuardianAimRules.nextEatPulse(7, false, 20).pulse());
        assertFalse(GuardianAimRules.nextEatPulse(7, false, 20).expired(),
                "снятый флаг не гаснет повторно");
    }

    @Test
    void aim_sync_sends_once_per_change_and_skips_busy_tacz() {
        assertTrue(GuardianAimRules.needsAimSync(false, true, false, false, false, false),
                "поза изменилась — команду отправляем");
        assertFalse(GuardianAimRules.needsAimSync(true, true, false, false, false, true),
                "всё совпало — молчим");
        assertTrue(GuardianAimRules.needsAimSync(true, true, false, false, false, false),
                "TaCZ сам снял aim — восстанавливаем");
        assertFalse(GuardianAimRules.needsAimSync(true, true, true, false, false, false),
                "во время перезарядки aim не трогаем");
        assertFalse(GuardianAimRules.needsAimSync(true, true, false, true, false, false),
                "во время досылания — не трогаем");
        assertFalse(GuardianAimRules.needsAimSync(true, true, false, false, true, false),
                "во время показа оружия — не трогаем");
    }
}
