package com.phian404.survivalpoints.camp.layout;

/**
 * Профиль перехода между двором лагеря и внешним рельефом.
 *
 * <p>Только арифметика высот: насколько полого поднимается или срезается
 * полоса перехода и до какого уровня вообще можно поднимать землю у стены.
 * Постановку блоков делает генератор, поэтому правила проверяются обычным
 * JUnit-тестом.
 */
public final class CampEdgeProfile {

    private CampEdgeProfile() {
    }

    /**
     * Высота перехода между двором и рельефом местности.
     *
     * <p>{@code t = 0} даёт уровень двора, {@code t = 1} — уровень местности.
     * Между ними высота меняется плавно, поэтому резкой квадратной границы
     * не возникает.
     *
     * @param courtyardY уровень поверхности двора
     * @param naturalY   уровень поверхности местности
     * @param t          доля удаления от периметра (0..1)
     * @return расчётный уровень поверхности перехода
     */
    public static int blendedSurfaceY(int courtyardY, int naturalY, double t) {
        return (int) Math.round(courtyardY + (naturalY - courtyardY) * t);
    }

    /**
     * Предел, до которого внешняя поверхность вправе подниматься у стены.
     *
     * <p>Стена должна выступать над землёй не меньше чем на
     * {@code minExposure}, иначе периметр перепрыгивается снаружи. Пол
     * двора лежит на {@code floorY}, блок поверхности — на {@code floorY - 1},
     * поэтому сверху остаётся ровно один блок запаса.
     *
     * @param floorY      уровень пола двора
     * @param minExposure минимальный видимый выступ стены
     * @return наибольший допустимый уровень внешней поверхности
     */
    public static int maxOuterY(int floorY, int minExposure) {
        return floorY + 1 - minExposure;
    }

    /**
     * Уровень, до которого срезается слишком высокий рельеф на кольце.
     *
     * <p>Не выше плавного профиля и не выше «одно кольцо — один блок»:
     * срез уходит вверх ступенями, а не стенкой у самого периметра.
     *
     * @param courtyardY уровень поверхности двора
     * @param outerY     уровень внешней поверхности на этой колонке
     * @param step       номер кольца от периметра (1..margin)
     * @param margin     ширина полосы перехода в клетках
     * @return целевой уровень поверхности после среза
     */
    public static int cutTargetY(int courtyardY, int outerY, int step, int margin) {
        int blended = blendedSurfaceY(courtyardY, outerY, t(step, margin));
        return Math.min(blended, courtyardY + step - 1);
    }

    /**
     * Уровень, до которого подсыпается низкий рельеф на кольце.
     *
     * <p>Не выше плавного профиля и не выше предыдущего кольца плюс блок:
     * даже при крутом рельефе переход остаётся пологим, а не превращается
     * в стену.
     *
     * @param courtyardY уровень поверхности двора
     * @param naturalY   уровень поверхности местности на этой колонке
     * @param step       номер кольца от периметра (1..margin)
     * @param margin     ширина полосы перехода в клетках
     * @return целевой уровень поверхности после подсыпки
     */
    public static int fillTargetY(int courtyardY, int naturalY, int step, int margin) {
        int blended = blendedSurfaceY(courtyardY, naturalY, t(step, margin));
        double previousT = Math.max(0.0D, t(step, margin) - 1.0D / margin);
        int previousY = blendedSurfaceY(courtyardY, naturalY, previousT);
        return Math.min(blended, previousY + 1);
    }

    /**
     * Нужен ли переход вообще: перепад в один блок игрок переступает сам,
     * и переход только добавил бы уступ на ровной местности.
     *
     * @param courtyardY уровень поверхности двора
     * @param naturalY   уровень поверхности местности
     * @param minDrop    перепад, который переступается без перехода
     * @return {@code true}, если переход не нужен
     */
    public static boolean skipsTransition(int courtyardY, int naturalY, int minDrop) {
        return courtyardY - naturalY <= minDrop;
    }

    private static double t(int step, int margin) {
        return (double) step / margin;
    }
}
