package com.phian404.survivalpoints.entity.rules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Обязанность у калитки: когда она нужна и кто вправе её взять.
 */
class GateDutyRulesTest {

    @Test
    void matching_state_needs_no_duty() {
        assertEquals(GateDutyRules.Duty.NONE, GateDutyRules.duty(true, true));
        assertEquals(GateDutyRules.Duty.NONE, GateDutyRules.duty(false, false));
    }

    @Test
    void mismatched_state_asks_for_the_missing_action() {
        assertEquals(GateDutyRules.Duty.CLOSE, GateDutyRules.duty(false, true));
        assertEquals(GateDutyRules.Duty.OPEN, GateDutyRules.duty(true, false));
    }

    @Test
    void closing_waits_for_everyone_to_come_in() {
        assertFalse(GateDutyRules.mayClose(true), "житель за забором");
        assertTrue(GateDutyRules.mayClose(false), "все во дворе");
    }

    @Test
    void busy_or_fighting_resident_is_not_free() {
        assertTrue(GateDutyRules.freeForDuty(false, false));
        assertFalse(GateDutyRules.freeForDuty(true, false), "в бою");
        assertFalse(GateDutyRules.freeForDuty(false, true), "занят своей задачей");
        assertFalse(GateDutyRules.freeForDuty(true, true));
    }

    @Test
    void resident_gets_ten_seconds_before_the_task_moves_on() {
        assertFalse(GateDutyRules.expired(100L, 250L, 200L), "ещё идёт");
        assertFalse(GateDutyRules.expired(100L, 299L, 200L), "последний тик ещё его");
        assertTrue(GateDutyRules.expired(100L, 300L, 200L), "время вышло");
    }
}
