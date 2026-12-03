package com.phian404.survivalpoints.camp.farm;

import com.phian404.survivalpoints.camp.CampTuning;

/**
 * Правила апгрейда слота фермы: {@code farm_lvl1} → {@code farm_lvl2}.
 *
 * <p>Только проверки и тексты отказов: ни уровня, ни блоков, ни данных лагеря.
 * Поэтому правила проверяются обычным JUnit-тестом, а генератор занимается
 * только постановкой блоков.
 *
 * <p>Порядок проверок важен: сначала существование слота, затем его вид, затем
 * модуль и только потом признак правки игроком. Так отладочный обход
 * ({@code force}) не отменяет проверку модуля — принудительно можно обойти
 * только защиту от изменённого слота.
 */
public final class FarmUpgradeRules {

    /** Слот, который поддерживает апгрейд; остальные слоты только строятся. */
    public static final String FARM_SLOT = CampTuning.FARM_SLOT;

    private FarmUpgradeRules() {
    }

    /**
     * Состояние слота, нужное для проверки апгрейда.
     *
     * @param moduleId id модуля, стоящего в слоте
     * @param modified {@code true}, если игрок менял слот после постройки
     */
    public record SlotState(String moduleId, boolean modified) {
    }

    /**
     * Проверить, можно ли апгрейдить слот фермы.
     *
     * @param slotId требуемый слот (из команды или отладочной команды)
     * @param slot   состояние слота, либо {@code null}, если слота нет
     * @param force  игнорировать признак {@code modified}
     * @return причина отказа или {@code null}, если апгрейд разрешён
     */
    public static String check(String slotId, SlotState slot, boolean force) {
        if (slot == null) {
            return "Слот " + slotId + " не найден";
        }
        if (!FARM_SLOT.equals(slotId)) {
            return "Апгрейд поддерживается только для слота " + FARM_SLOT;
        }
        if (!CampTuning.FARM_MODULE_LVL1.equals(slot.moduleId())) {
            return "В слоте " + slotId + " модуль " + slot.moduleId()
                    + " — апгрейд возможен только с " + CampTuning.FARM_MODULE_LVL1;
        }
        if (slot.modified() && !force) {
            return "Слот " + slotId + " изменён игроком. Апгрейд отменён "
                    + "(принудительно — с force)";
        }
        return null;
    }
}
