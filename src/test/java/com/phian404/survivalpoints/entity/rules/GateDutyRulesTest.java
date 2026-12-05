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
    void guard_gets_the_first_window() {
        assertTrue(GateDutyRules.mayTake(true, true, 100L, 100L, 100L), "страж сразу");
        assertFalse(GateDutyRules.mayTake(false, true, 100L, 150L, 100L), "окно ещё идёт");
    }

    @Test
    void free_pool_takes_over_after_the_guard_window() {
        assertTrue(GateDutyRules.mayTake(false, true, 100L, 200L, 100L), "окно истекло");
        assertTrue(GateDutyRules.mayTake(false, false, 100L, 100L, 100L), "стража нет");
    }

    @Test
    void nobody_to_send_switches_the_gate_directly() {
        assertTrue(GateDutyRules.applyDirectly(false, 0L, 0L, 200L), "пустой лагерь");
    }

    @Test
    void resident_gets_time_before_the_fallback() {
        assertFalse(GateDutyRules.applyDirectly(true, 100L, 250L, 200L), "ещё идёт");
        assertTrue(GateDutyRules.applyDirectly(true, 100L, 300L, 200L), "время вышло");
    }
}
