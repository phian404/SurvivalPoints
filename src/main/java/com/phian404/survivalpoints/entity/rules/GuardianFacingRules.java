package com.phian404.survivalpoints.entity.rules;

import com.phian404.survivalpoints.config.GuardianTuning;

import java.util.UUID;

/**
 * Математика плавных поворотов стража — чистое правило без записи состояния.
 *
 * <p>Шаг за тик считался в трёх местах {@code BaseGuardianEntity} одинаково:
 * доворот корпуса, доворот головы и наклон головы. Здесь только расчёт и
 * решения «кто поворачивается первым» и «пора ли доворачивать корпус»; какое
 * поле получит результат и когда сущность отправит пакет поворота, решает она
 * сама.
 *
 * <p>Класс намеренно не тянет {@code Mth}: правило проверяется обычными
 * JUnit-тестами, где классов Minecraft нет.
 */
public final class GuardianFacingRules {

    /** Полный оборот в градусах. */
    private static final float FULL_TURN = 360.0F;

    /** Половина оборота — граница приведения курса. */
    private static final float HALF_TURN = 180.0F;

    private GuardianFacingRules() {
    }

    /**
     * Результат шага доворота.
     *
     * @param yaw     курс после шага
     * @param snapped доворот дошёл до цели (разница не больше угла схлопывания)
     */
    public record YawStep(float yaw, boolean snapped) {
    }

    /**
     * Приводит угол к диапазону {@code [-180, 180)}, как {@code Mth.wrapDegrees}.
     *
     * @param degrees угол в градусах
     * @return тот же угол в короткой записи
     */
    public static float wrapDegrees(float degrees) {
        float value = degrees % FULL_TURN;
        if (value >= HALF_TURN) {
            value -= FULL_TURN;
        }
        if (value < -HALF_TURN) {
            value += FULL_TURN;
        }
        return value;
    }

    /**
     * Один тик доворота: экспоненциальное сглаживание с ограничением шага.
     *
     * <p>Если остаток меньше {@link GuardianTuning#FACE_SNAP_ANGLE}, курс
     * прилипает к цели — иначе дробный шаг бесконечно висел бы на десятых
     * градуса и {@code snapped} никогда не стал бы {@code true}.
     *
     * @param current    текущий курс, градусы
     * @param desired    желаемый курс, градусы
     * @param maxStepDeg предел шага за тик (у головы он больше, чем у корпуса)
     * @return новый курс и признак «дошли»
     */
    public static YawStep advance(float current, float desired, float maxStepDeg) {
        float diff = wrapDegrees(desired - current);
        if (Math.abs(diff) <= GuardianTuning.FACE_SNAP_ANGLE) {
            return new YawStep(desired, true);
        }
        float step = clamp(diff * GuardianTuning.FACE_SMOOTHING, -maxStepDeg, maxStepDeg);
        return new YawStep(wrapDegrees(current + step), false);
    }

    /**
     * Сначала поворачивается голова, корпус догоняет её следом.
     *
     * <p>Последовательный разворот включается только когда страж стоит на
     * месте и лицом к цели. Активный strafe (в том числе отступление лицом к
     * врагу), отступление и движение по маршруту сохраняют одновременный
     * поворот: иначе разворот менял бы направление шага.
     *
     * @param bodyFacesTarget   корпус уже смотрит на цель
     * @param stepActive        включён собственный шаг control-а движения
     * @param retreating        страж отступает
     * @param horizontalSpeedSqr квадрат горизонтальной скорости, блоки за тик
     * @return {@code true} — голову вести первой
     */
    public static boolean headFirstTurn(boolean bodyFacesTarget, boolean stepActive,
            boolean retreating, double horizontalSpeedSqr) {
        return bodyFacesTarget
                && !stepActive
                && !retreating
                && horizontalSpeedSqr <= GuardianTuning.FACE_HEAD_FIRST_MAX_SPEED_SQR;
    }

    /**
     * Голова дошла до порога, с которого корпус начинает доворачиваться следом.
     *
     * <p>Совпадение знаков важно: корпус догоняет голову только когда обе
     * отклонены в одну сторону. Иначе на первых тиках, пока голова ещё
     * смотрит в сторону, корпус уже начинал бы разворот вслепую.
     *
     * @param headOffset   отклонение головы от корпуса, градусы
     * @param targetOffset отклонение цели от корпуса, градусы
     * @return {@code true} — пора вести корпус
     */
    public static boolean headReachedTurnStart(float headOffset, float targetOffset) {
        return Math.abs(targetOffset) > GuardianTuning.BODY_TURN_START_DEG
                && Math.signum(headOffset) == Math.signum(targetOffset)
                && Math.abs(headOffset) >= GuardianTuning.BODY_TURN_START_DEG
                        - GuardianTuning.FACE_SNAP_ANGLE;
    }

    /**
     * Состояние последовательного разворота «голова → корпус» на входе тика.
     *
     * @param bodyYaw        курс корпуса, градусы
     * @param headYaw        курс головы, градусы
     * @param targetId       цель, ради которой идёт разворот, может быть {@code null}
     * @param bodyTurnActive корпус уже догоняет голову
     */
    public record HeadLedTurnState(float bodyYaw, float headYaw, UUID targetId,
            boolean bodyTurnActive) {
    }

    /**
     * Состояние разворота после тика.
     *
     * @param bodyYaw        курс корпуса, градусы
     * @param headYaw        курс головы, градусы
     * @param targetId       цель, ради которой идёт разворот, может быть {@code null}
     * @param bodyTurnActive корпус уже догоняет голову
     */
    public record HeadLedTurnResult(float bodyYaw, float headYaw, UUID targetId,
            boolean bodyTurnActive) {
    }

    /**
     * Один тик разворота к цели с последовательным ведением головы.
     *
     * <p>Пока {@code headFirstTurn} включён, работает двухэтапная схема: голова
     * поворачивается к новой цели, корпус стоит; когда отклонение головы дошло
     * до порога {@link GuardianTuning#BODY_TURN_START_DEG}, корпус начинает
     * прежний плавный доворот, а голова продолжает сопровождать цель. Смена
     * цели сбрасывает второй этап, чтобы корпус не догонял голову, повёрнутую
     * к прежнему врагу.
     *
     * <p>Без последовательного ведения (в движении, при отступлении) корпус и
     * голова доворачиваются одновременно — это не меняет направление шага.
     *
     * @param state        состояние на начало тика
     * @param desiredYaw   курс на цель, градусы
     * @param targetId     цель текущего тика
     * @param headFirstTurn голова ведёт первой (см. {@link #headFirstTurn})
     * @return состояние после тика
     */
    public static HeadLedTurnResult headLedTurn(HeadLedTurnState state, float desiredYaw,
            UUID targetId, boolean headFirstTurn) {
        float bodyYaw = state.bodyYaw();
        float headYaw = state.headYaw();
        UUID activeTarget = state.targetId();
        boolean bodyTurnActive = state.bodyTurnActive();

        if (headFirstTurn) {
            if (activeTarget == null || !activeTarget.equals(targetId)) {
                activeTarget = targetId;
                bodyTurnActive = false;
            }
        } else {
            activeTarget = null;
            bodyTurnActive = false;
        }

        if (headFirstTurn) {
            headYaw = advance(headYaw, desiredYaw, GuardianTuning.FACE_HEAD_SPEED_DEG).yaw();
            float targetOffset = wrapDegrees(desiredYaw - bodyYaw);
            float headOffset = headOffset(headYaw, bodyYaw, GuardianTuning.MAX_HEAD_YAW_OFFSET);
            headYaw = wrapDegrees(bodyYaw + headOffset);

            if (!bodyTurnActive && headReachedTurnStart(headOffset, targetOffset)) {
                bodyTurnActive = true;
            }
            if (bodyTurnActive) {
                YawStep step = advance(bodyYaw, desiredYaw, GuardianTuning.FACE_TURN_SPEED_DEG);
                bodyYaw = step.yaw();
                if (step.snapped()) {
                    bodyTurnActive = false;
                }
            }
        } else {
            bodyYaw = advance(bodyYaw, desiredYaw, GuardianTuning.FACE_TURN_SPEED_DEG).yaw();
            headYaw = advance(headYaw, desiredYaw, GuardianTuning.FACE_HEAD_SPEED_DEG).yaw();
        }

        return new HeadLedTurnResult(bodyYaw, headYaw, activeTarget, bodyTurnActive);
    }

    /**
     * Отклонение головы от корпуса, ужатое до предела поворота головы.
     *
     * @param headYaw  курс головы, градусы
     * @param bodyYaw  курс корпуса, градусы
     * @param limitDeg предел отклонения
     * @return отклонение в градусах в диапазоне {@code [-limitDeg, limitDeg]}
     */
    public static float headOffset(float headYaw, float bodyYaw, float limitDeg) {
        return clamp(wrapDegrees(headYaw - bodyYaw), -limitDeg, limitDeg);
    }

    /**
     * Курс головы после ограничения отклонения от корпуса.
     *
     * @param headYaw  курс головы, градусы
     * @param bodyYaw  курс корпуса (или тот, который увидит клиент), градусы
     * @param limitDeg предел отклонения
     * @return развёрнутый курс головы
     */
    public static float limitedHeadYaw(float headYaw, float bodyYaw, float limitDeg) {
        return wrapDegrees(bodyYaw + headOffset(headYaw, bodyYaw, limitDeg));
    }

    /**
     * Желаемый наклон головы на цель.
     *
     * <p>Пустая разница по высоте и горизонтали даёт ровно {@code 0}: считать
     * {@code atan2(0, 0)} незачем, а на клиенте ноль означает «смотреть прямо».
     *
     * @param dy         разница высот глаз, блоки
     * @param horizontal горизонтальное расстояние, блоки
     * @param limitDeg   предел наклона
     * @return наклон в градусах в диапазоне {@code [-limitDeg, limitDeg]}
     */
    public static float pitchTowards(double dy, double horizontal, float limitDeg) {
        float desiredPitch = 0.0F;
        if (horizontal > 1.0E-4D || Math.abs(dy) > 1.0E-4D) {
            desiredPitch = (float) (-Math.toDegrees(Math.atan2(dy, horizontal)));
        }
        return clamp(desiredPitch, -limitDeg, limitDeg);
    }

    /**
     * Ограничение значения отрезком.
     *
     * @param value значение
     * @param min   нижняя граница
     * @param max   верхняя граница
     * @return значение внутри границ
     */
    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
