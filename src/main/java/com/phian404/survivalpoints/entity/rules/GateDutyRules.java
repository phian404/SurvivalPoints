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
     * Истекло ли время, отведённое исполнителю.
     *
     * <p>Створку переключает только NPC. Если выданный исполнитель не успел за
     * отведённое время, задача не выполняется «за него», а передаётся
     * следующему свободному жителю.
     *
     * @param assignedAt    тик, когда задача была выдана
     * @param now           текущий тик
     * @param timeoutTicks  сколько тиков даётся исполнителю
     * @return {@code true}, если пора передавать задачу дальше
     */
    public static boolean expired(long assignedAt, long now, long timeoutTicks) {
        return now - assignedAt >= timeoutTicks;
    }
}
