package com.phian404.survivalpoints.camp.farm;

import com.phian404.survivalpoints.camp.CampTuning;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Правила апгрейда фермы: порядок проверок и тексты отказов.
 *
 * <p>Проверяется именно порядок: {@code force} обходит только защиту от
 * изменённого слота, но не отменяет проверку модуля и слота.
 */
class FarmUpgradeRulesTest {

    private static final String SLOT = FarmUpgradeRules.FARM_SLOT;
    private static final FarmUpgradeRules.SlotState READY =
            new FarmUpgradeRules.SlotState(CampTuning.FARM_MODULE_LVL1, false);

    @Test
    void ready_slot_is_allowed() {
        assertNull(FarmUpgradeRules.check(SLOT, READY, false), "готовый слот нельзя отклонять");
    }

    @Test
    void missing_slot_is_refused_by_name() {
        String refusal = FarmUpgradeRules.check(SLOT, null, false);
        assertNotNull(refusal, "отсутствующий слот должен отклоняться");
        assertTrue(refusal.contains(SLOT), "в отказе должен быть id слота: " + refusal);
    }

    @Test
    void force_does_not_bypass_missing_slot_or_wrong_module() {
        assertNotNull(FarmUpgradeRules.check(SLOT, null, true),
                "force не должен подменять отсутствующий слот");
        FarmUpgradeRules.SlotState upgraded =
                new FarmUpgradeRules.SlotState(CampTuning.FARM_MODULE_LVL2, false);
        assertNotNull(FarmUpgradeRules.check(SLOT, upgraded, true),
                "force не должен разрешать апгрейд уже улучшенной фермы");
    }

    @Test
    void other_slots_are_refused() {
        String refusal = FarmUpgradeRules.check("watchtower", READY, false);
        assertNotNull(refusal, "чужой слот апгрейду не подлежит");
        assertTrue(refusal.contains(SLOT), "в отказе должен быть назван слот фермы: " + refusal);
    }

    @Test
    void modified_slot_needs_force() {
        FarmUpgradeRules.SlotState edited =
                new FarmUpgradeRules.SlotState(CampTuning.FARM_MODULE_LVL1, true);
        assertNotNull(FarmUpgradeRules.check(SLOT, edited, false),
                "изменённый слот без force должен отклоняться");
        assertNull(FarmUpgradeRules.check(SLOT, edited, true),
                "с force изменённый слот разрешён");
    }

    @Test
    void refusal_texts_are_distinct() {
        String missing = FarmUpgradeRules.check(SLOT, null, false);
        String foreignSlot = FarmUpgradeRules.check("watchtower", READY, false);
        String wrongModule = FarmUpgradeRules.check(SLOT,
                new FarmUpgradeRules.SlotState(CampTuning.FARM_MODULE_LVL2, false), false);
        String edited = FarmUpgradeRules.check(SLOT,
                new FarmUpgradeRules.SlotState(CampTuning.FARM_MODULE_LVL1, true), false);
        assertTrue(!missing.equals(foreignSlot) && !wrongModule.equals(edited),
                "разные причины отказа должны давать разные тексты");
        assertTrue(wrongModule.contains(CampTuning.FARM_MODULE_LVL1),
                "в отказе по модулю должен быть ожидаемый модуль: " + wrongModule);
        assertEquals(4, java.util.Set.of(missing, foreignSlot, wrongModule, edited).size(),
                "все четыре причины должны отличаться друг от друга");
    }
}
