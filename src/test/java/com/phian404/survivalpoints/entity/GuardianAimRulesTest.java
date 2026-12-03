package com.phian404.survivalpoints.entity;

import com.phian404.survivalpoints.config.GuardianTuning;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
}
