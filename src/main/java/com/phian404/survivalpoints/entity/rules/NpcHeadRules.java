package com.phian404.survivalpoints.entity.rules;

/**
 * Ограничение шага головы NPC за один тик — чистое правило без состояния.
 *
 * <p>Ванильные {@code LookControl} и {@code RandomLookAroundGoal} могут
 * повернуть голову на полсотни градусов за тик. Ограничение ставится по итогу
 * тика: сравнивается положение на входе в тик с итоговым, иначе несколько
 * мелких шагов внутри тика дают один крупный рывок.
 *
 * <p>Класс не тянет {@code Mth}: правило проверяется обычными JUnit-тестами.
 */
public final class NpcHeadRules {

    private NpcHeadRules() {
    }

    /**
     * Курс головы, ужатый до {@code maxStep} от положения на входе в тик.
     *
     * <p>Сравнение идёт по короткой дуге, поэтому переход через 180° не
     * считается рывком на 350°.
     *
     * @param before  курс на входе в тик, градусы
     * @param after   курс по итогу тика, градусы
     * @param maxStep предел шага за тик, градусы
     * @return курс не дальше {@code maxStep} от {@code before}
     */
    public static float clampYawStep(float before, float after, float maxStep) {
        float delta = GuardianFacingRules.wrapDegrees(after - before);
        if (Math.abs(delta) <= maxStep) {
            return after;
        }
        return before + Math.max(-maxStep, Math.min(maxStep, delta));
    }

    /**
     * Наклон головы, ужатый до {@code maxStep} от положения на входе в тик.
     *
     * <p>Наклон не заворачивается: он ограничен пределами головы, поэтому
     * считается простой разницей.
     *
     * @param before  наклон на входе в тик, градусы
     * @param after   наклон по итогу тика, градусы
     * @param maxStep предел шага за тик, градусы
     * @return наклон не дальше {@code maxStep} от {@code before}
     */
    public static float clampPitchStep(float before, float after, float maxStep) {
        float delta = after - before;
        if (Math.abs(delta) <= maxStep) {
            return after;
        }
        return before + Math.max(-maxStep, Math.min(maxStep, delta));
    }
}
