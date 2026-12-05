package com.phian404.survivalpoints.entity.rules;

/**
 * Правила временной обязанности у калитки.
 *
 * <p>Чистые правила без {@code net.minecraft}: какое состояние створки требует
 * расписание, можно ли её закрывать и кто из жителей вправе взяться за дело
 * первым. Задачу выдаёт {@code CampGateManager}, а этот класс только отвечает
 * на вопросы, поэтому он покрыт обычным JUnit.
 */
public final class GateDutyRules {

    /** Что нужно сделать со створкой. */
    public enum Duty {
        NONE, OPEN, CLOSE
    }

    private GateDutyRules() {
    }

    /**
     * Обязанность, нужная при текущем состоянии створки.
     *
     * @param desiredOpen какой должна быть створка по расписанию
     * @param gateOpen    открыта ли она сейчас
     * @return что делать или {@link Duty#NONE}, если расхождения нет
     */
    public static Duty duty(boolean desiredOpen, boolean gateOpen) {
        if (desiredOpen == gateOpen) {
            return Duty.NONE;
        }
        return desiredOpen ? Duty.OPEN : Duty.CLOSE;
    }

    /** Закрывать можно, только когда никого из лагеря нет за забором. */
    public static boolean mayClose(boolean residentOutside) {
        return !residentOutside;
    }

    /** Свободен ли житель: не в бою и без собственной задачи. */
    public static boolean freeForDuty(boolean inCombat, boolean hasTask) {
        return !inCombat && !hasTask;
    }

    /**
     * Может ли житель взять обязанность сейчас.
     *
     * <p>Пока в лагере есть живой страж, первое окно принадлежит ему: он и так
     * возвращается через калитку. Если страж не взялся за отведённое время,
     * дело открывается свободному пулу.
     */
    public static boolean mayTake(boolean guardian, boolean guardAvailable,
                                  long dutyStart, long now, long guardWindow) {
        if (!guardAvailable || now - dutyStart >= guardWindow) {
            return true;
        }
        return guardian;
    }

    /**
     * Пора ли переключить створку без NPC.
     *
     * <p>Прямое переключение — предохранитель: если в лагере некого послать
     * или никто не взялся за отведённое время, калитка не должна остаться
     * открытой на ночь.
     */
    public static boolean applyDirectly(boolean eligibleResidentPresent,
                                        long dutyStart, long now, long timeoutTicks) {
        return !eligibleResidentPresent || now - dutyStart >= timeoutTicks;
    }
}
