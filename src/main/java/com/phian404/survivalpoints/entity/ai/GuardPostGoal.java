package com.phian404.survivalpoints.entity.ai;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.gate.CampGateAccess;
import com.phian404.survivalpoints.camp.layout.CampBorder;
import com.phian404.survivalpoints.camp.model.CampPost;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSchedule;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.config.GuardianFeatureFlags;
import com.phian404.survivalpoints.config.GuardianTuning;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/**
 * Стоянка стража на своём посту лагеря.
 *
 * <p>В покое страж идёт к посту, который ему назначил лагерь
 * ({@link CampRecord#getPostOf}), встаёт в его точку и осматривается: у стены
 * и ворот — сектор наружу, на башне — медленный полный оборот. Из боя страж
 * выходит на пост сам: бой ведут голы с более высоким приоритетом, а этот гол
 * снова получает управление, когда цели нет.
 *
 * <p>Патрульный пост ({@link CampPost.Type#PATROL}) гол не занимает: по смыслу
 * это обход, его ведёт обычная прогулка по лагерю.
 */
public class GuardPostGoal extends Goal {

    /** Насколько близко к точке поста считается, что страж уже на месте (1.5 блока). */
    private static final double ARRIVE_SQR = 2.25D;

    /** Радиус, из которого стража можно довести прямо в клетку поста (2 блока). */
    private static final double NUDGE_RANGE_SQR = 4.0D;

    /** Сколько тиков доводить в клетку, прежде чем принять соседнюю (3 с). */
    private static final int NUDGE_MAX = 60;

    /**
     * Сколько тиков страж может не приближаться к посту, прежде чем гол уступит.
     *
     * <p>Нужен на случай недостижимого поста (верх башни без прохода, пост
     * за забором): без предела страж бесконечно бился бы в стену, а с ним —
     * уходит на обход и пробует снова позже.
     */
    private static final int STALL_TICKS = 300;

    /** Пауза перед новой попыткой занять недостижимый пост (тики). */
    private static final int RETRY_TICKS = 600;

    /** Короткая пауза, когда вышку сменил пост во дворе (тики). */
    private static final int TOWER_RETRY_TICKS = 20;

    /** Насколько близко к недостижимому посту страж всё же несёт службу (8 блоков²). */
    private static final double STALL_FALLBACK_SQR = 64.0D;

    /** Сколько тиков спуска может не давать прогресса, прежде чем страж сдастся. */
    private static final int DESCEND_STALL_TICKS = 60;

    /** Сколько тиков после переноса на лестницу даём спуску, прежде чем сдаться. */
    private static final int DESCEND_SNAP_GRACE = 40;

    /** Как часто перестраивать маршрут к клетке у лестницы при спуске (тики). */
    private static final int DESCEND_REPATH_TICKS = 20;

    /** Сколько тиков без прогресса на настиле терпеть, прежде чем перенести к проёму. */
    private static final int DESCEND_SNAP_TICKS = 25;

    /**
     * Скорость подъёма по лестнице, блоков за тик.
     *
     * <p>Гравитация съедает 0.08, поэтому страж поднимается примерно на 0.06
     * блока за тик — вдвое медленнее прежних 0.12.
     */
    private static final double CLIMB_RISE = 0.14D;

    /** Боковое подруливание при подъёме и выходе с лестницы. */
    private static final double CLIMB_DRIFT = 0.08D;

    /** С какого расстояния страж у колонки начинает подъём, а не идёт к ней (0.6 блока). */
    private static final double CLIMB_REACH_SQR = 0.36D;

    /** С какого расстояния страж сам открывает створку, чтобы пройти (2.5 блока). */
    private static final double GATE_REACH_SQR = 6.25D;

    /** Радиус поиска лестницы вокруг клетки поста (блоки). */
    private static final int LADDER_SCAN_RADIUS = 3;

    /** Глубина поиска лестницы под постом (блоки). */
    private static final int LADDER_SCAN_DEPTH = 8;

    private final BaseGuardianEntity guardian;

    private CampPost post;
    private CampSchedule phase;
    private Vec3 postVec = Vec3.ZERO;
    private float outwardYaw;
    private boolean arrived;
    /** Пост вычислен на ходу (двор у ворот), поэтому его нет в списке постов лагеря. */
    private boolean derived;
    /** Низ колонки лестницы, по которой страж поднимается к посту. */
    @Nullable
    private BlockPos ladderBase;
    /** Верх колонки лестницы: выше него страж выходит на настил. */
    @Nullable
    private BlockPos ladderTop;
    /** Вышка, до которой дойти не удалось: второй раз за те же сутки не пробуем. */
    @Nullable
    private UUID failedTowerId;
    private CampSchedule failedTowerPhase;
    /** Номер суток, в которые вышка не покорилась: на следующую ночь пробуем снова. */
    private long failedTowerDay = Long.MIN_VALUE;
    /** {@code arrived} получен стоя в клетке поста, а не запасным «рядом». */
    private boolean inCellOnArrival;
    /** Корпус уже довёрнут к внешней стороне поста: автоповорота больше нет. */
    private boolean facingSettled;
    /** Страж уходит с настила вниз по лестнице, а не прыжком. */
    private boolean descending;
    /** Временный запрос спуска с вышки ради назначенной обязанности калитки. */
    private boolean gateDutyDescentRequested;
    private int descendTicks;
    private int descendRepath;
    /** Клетка у лестницы, к которой сейчас идёт спуск (диагностика маршрута). */
    @Nullable
    private BlockPos descendTarget;
    private double descendBestY;
    private double descendBestDistSqr = Double.MAX_VALUE;
    /** Тики без прогресса на настиле: пора перенести стража к проёму. */
    private int descendStall;
    private boolean abandoned;
    /** Клетка, к которой построен текущий маршрут (сброс при смене цели). */
    @Nullable
    private BlockPos navTargetCell;
    private int repathTicks;
    private int nudgeTicks;
    private double bestDistSqr = Double.MAX_VALUE;
    private int lastProgressTick;
    private int retryAtTick;

    public GuardPostGoal(BaseGuardianEntity guardian) {
        this.guardian = guardian;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        if (!GuardianFeatureFlags.isEnabled(GuardianFeatureFlags.Flag.POST)) {
            return false;
        }
        if (this.guardian.getTarget() != null) {
            return false;
        }
        if (this.guardian.tickCount < this.retryAtTick) {
            return false;
        }
        if (!(this.guardian.level() instanceof ServerLevel level)) {
            return false;
        }
        CampRecord camp = camp(level);
        if (camp == null) {
            return false;
        }
        CampSchedule current = CampSchedule.of(level);
        if (this.gateDutyDescentRequested && this.post != null
                && this.post.getType() == CampPost.Type.TOWER
                && this.guardian.getY() > this.post.getPos().getY() - 1.2D) {
            this.phase = current;
            this.postVec = Vec3.atBottomCenterOf(this.post.getPos());
            return true;
        }
        if (current == CampSchedule.EVENING && this.guardian.isEveningRestSelected()) {
            // Любое выбранное вечернее занятие важнее поста: палатка, костёр
            // и прогулка должны действительно освобождать стража от службы.
            return false;
        }
        Choice preferred = preferredPost(level, camp, current);
        if (preferred == null) {
            return false;
        }
        this.phase = current;
        this.post = preferred.post();
        this.derived = preferred.derived();
        this.postVec = Vec3.atBottomCenterOf(preferred.post().getPos());
        this.outwardYaw = outwardYaw(camp, preferred.post());
        return true;
    }

    @Override
    public void start() {
        this.arrived = false;
        this.inCellOnArrival = false;
        this.facingSettled = false;
        this.descending = false;
        this.abandoned = false;
        this.repathTicks = 0;
        this.nudgeTicks = 0;
        this.navTargetCell = null;
        this.forgetLadder();
        this.bestDistSqr = Double.MAX_VALUE;
        this.lastProgressTick = this.guardian.tickCount;
        // Цель прошлого голa (пост, бой, калитка) глушит первый маршрут:
        // navigateTo считает её «не сдвинувшейся» и не строит путь.
        this.guardian.resetNavigationTarget();
        // Пост — дежурство с оружием: снимаем залипший после калитки флаг.
        this.guardian.setWeaponHolstered(false);
        if (this.gateDutyDescentRequested && this.post != null
                && this.post.getType() == CampPost.Type.TOWER
                && this.guardian.level() instanceof ServerLevel level
                && this.startDescent(level)) {
            return;
        }
        this.walkToPost();
    }

    @Override
    public boolean canContinueToUse() {
        if (this.abandoned) {
            return false;
        }
        if (!(this.guardian.level() instanceof ServerLevel level)) {
            return false;
        }
        // Смена фазы суток меняет и пост: гол уступает, canUse выберет новый.
        CampSchedule current = CampSchedule.of(level);
        if (this.gateDutyDescentRequested) {
            return this.descending || this.startDescent(level);
        }
        if (current != this.phase) {
            // При любой смене распорядка пост заканчивается. Если страж на
            // вышке, сначала выполняется конечная попытка спуска по лестнице.
            return this.descending || this.startDescent(level);
        }
        // Ночью, войдя во двор, страж меняет клетку у калитки на вышку.
        if (this.derived && current == CampSchedule.NIGHT) {
            CampRecord camp = camp(level);
            if (camp != null && insideYard(camp, this.guardian.blockPosition())) {
                CampPost tower = towerFor(camp);
                if (tower != null && !towerAlreadyFailed(tower)) {
                    return false;
                }
            }
        }
        return this.derived || this.postStillInCamp(level);
    }

    @Override
    public void tick() {
        if (this.descending) {
            if (!(this.guardian.level() instanceof ServerLevel level)) {
                this.descending = false;
                this.abandoned = true;
                return;
            }
            if (!this.descendStep(level)) {
                this.descending = false;
                // false означает либо успешное достижение земли, либо
                // исчерпание попытки. В обоих случаях этот экземпляр поста
                // должен завершиться: повторный startDescent() каждый тик
                // сбрасывал таймер и навсегда удерживал MOVE.
                this.abandoned = true;
                double groundThreshold = this.ladderBase != null
                        ? this.ladderBase.getY() + 0.8D
                        : this.post != null ? this.post.getPos().getY() - 1.2D : Double.NEGATIVE_INFINITY;
                boolean landed = this.guardian.onGround()
                        && this.guardian.getY() <= groundThreshold;
                if (!landed && this.post != null
                        && this.post.getType() == CampPost.Type.TOWER) {
                    this.failedTowerId = this.post.getId();
                    this.failedTowerPhase = this.phase;
                    this.failedTowerDay = dayNumber();
                    this.retryAtTick = this.guardian.tickCount + TOWER_RETRY_TICKS;
                }
            }
            return;
        }
        if (this.arrived) {
            // В клетку страж встал сам — если его оттуда сдвинули (толкнули,
            // бой, предмет под ногами), возвращаемся и встаём снова. Иначе он
            // так и стоит в соседней клетке, а гол считает его на посту.
            if (!this.inCellOnArrival) {
                // Служба «рядом»: пост недостижим, страж стоит на ближайшей
                // клетке. Дальше не двигаем — это его место до конца фазы.
                this.standOnPost();
                return;
            }
            if (this.guardian.blockPosition().equals(this.post.getPos())) {
                this.standOnPost();
                return;
            }
            this.arrived = false;
            this.inCellOnArrival = false;
            this.facingSettled = false;
            this.nudgeTicks = 0;
            this.repathTicks = 0;
            this.bestDistSqr = Double.MAX_VALUE;
            this.lastProgressTick = this.guardian.tickCount;
        }
        // Прибытие считается по клетке, а не по радиусу: pathfinder доводит до
        // соседней клетки, и страж замирал бы на диагонали от поста. Пока он
        // рядом, но не в клетке, доводим его туда напрямую.
        if (this.guardian.blockPosition().equals(this.post.getPos())) {
            this.arrived = true;
            this.inCellOnArrival = true;
            this.nudgeTicks = 0;
            this.standOnPost();
            return;
        }
        double distSqr = this.guardian.position().distanceToSqr(this.postVec);
        if (this.climbToPost()) {
            return;
        }
        if (this.guardian.onGround() && distSqr <= NUDGE_RANGE_SQR && this.nudgeUsable()) {
            this.nudgeTicks++;
            if (this.nudgeTicks <= NUDGE_MAX) {
                this.guardian.getNavigation().stop();
                this.guardian.getMoveControl().setWantedPosition(
                        this.post.getPos().getX() + 0.5D, this.post.getPos().getY(),
                        this.post.getPos().getZ() + 0.5D, GuardianTuning.NAV_SPEED);
                return;
            }
            // В клетку довести не удалось (проход занят, подъём): сначала
            // пробуем один шаг в клетку поста, иначе стоим рядом с ним — это
            // лучше, чем бесконечно биться в препятствие.
            if (this.stepIntoPost()) {
                return;
            }
            if (distSqr <= ARRIVE_SQR && !this.servedFromWrongSide()) {
                this.arrived = true;
                this.inCellOnArrival = false;
                this.nudgeTicks = 0;
                this.standOnPost();
                return;
            }
        }
        if (--this.repathTicks <= 0) {
            this.repathTicks = GuardianTuning.NAV_RETARGET_INTERVAL;
            this.walkToPost();
        }
        if (distSqr < this.bestDistSqr - 0.01D) {
            this.bestDistSqr = distSqr;
            this.lastProgressTick = this.guardian.tickCount;
        } else if (this.guardian.tickCount - this.lastProgressTick > STALL_TICKS) {
            // Пост недостижим (например, верх вышки без прохода). Если страж уже
            // у подножия — несёт службу оттуда, иначе пробует позже ещё раз.
            if (distSqr <= STALL_FALLBACK_SQR && !this.servedFromWrongSide()
                    && this.post.getType() != CampPost.Type.GATE) {
                this.arrived = true;
                this.inCellOnArrival = false;
                this.standOnPost();
            } else {
                this.abandoned = true;
                if (this.post.getType() == CampPost.Type.TOWER) {
                    // Вышка с этой ночи считается недостижимой: следующая
                    // попытка сразу берёт пост во дворе, а не бьётся в стену.
                    this.failedTowerId = this.post.getId();
                    this.failedTowerPhase = this.phase;
                    this.failedTowerDay = dayNumber();
                    this.retryAtTick = this.guardian.tickCount + TOWER_RETRY_TICKS;
                } else {
                    this.retryAtTick = this.guardian.tickCount + RETRY_TICKS;
                }
            }
        }
    }

    /** На месте ли страж уже сейчас (для отладки и тестов). */
    public boolean isAtPost() {
        return this.arrived;
    }

    /** Пост, который гол занял на текущую фазу суток (для отладки и тестов). */
    @Nullable
    public CampPost getPost() {
        return this.post;
    }

    private boolean alreadyAtGroundPost(ServerLevel level) {
        if (this.ladderBase != null || this.post == null) return false;
        CampRecord record = camp(level);
        return record != null && this.post.getPos().getY() <= record.getCenter().getY() + 1
                && this.guardian.getY() <= record.getCenter().getY() + 1.0D;
    }

    /**
     * Страж ещё не закончил спуск с вышки, а смена уже требует быть внизу.
     *
     * <p>Пока он не спустился, задачи нижних постов его не забирают: гол
     * калитки получает управление и ведёт стража к воротам напролом с настила —
     * он медленно ходит по краю и падает вместо спуска по лестнице.
     *
     * <p>Порог «внизу» — основание лестницы, а не клетка на блок ниже настила:
     * при вышки в три блока страж на середине колонки уже не считается
     * спускающимся, калитка перехватывает движение и сбрасывает его с лестницы.
     * Пока {@code descending}, спуск не прерывается ни при какой высоте.
     *
     * @return {@code true}, пока смена фазы или обязанность калитки не
     *         завершились спуском
     */
    public boolean mustLeaveTower(ServerLevel level) {
        if (alreadyAtGroundPost(level)) return false;
        if (this.post == null || this.post.getType() != CampPost.Type.TOWER) {
            return false;
        }
        boolean leavingPhase = this.phase != null && CampSchedule.of(level) != this.phase;
        if (!this.gateDutyDescentRequested && !leavingPhase) {
            return false;
        }
        double groundY = this.ladderBase != null
                ? this.ladderBase.getY() + 0.8D
                : this.post.getPos().getY() - 1.2D;
        return this.descending || this.guardian.getY() > groundY;
    }

    /**
     * Запросить штатный спуск с вышки перед выполнением обязанности калитки.
     * Задача калитки не должна вести стража напрямую с настила к воротам.
     */
    public boolean requestGateDutyDescent(ServerLevel level, CampPost tower) {
        if (tower == null || tower.getType() != CampPost.Type.TOWER
                || this.guardian.getY() <= tower.getPos().getY() - 1.2D) {
            return false;
        }
        this.post = tower;
        this.phase = CampSchedule.of(level);
        this.postVec = Vec3.atBottomCenterOf(tower.getPos());
        this.derived = false;
        CampRecord camp = camp(level);
        if (camp != null) {
            this.outwardYaw = outwardYaw(camp, tower);
        }
        this.gateDutyDescentRequested = true;
        return true;
    }

    /**
     * Дежурит ли страж сейчас на вышке: на текущую фазу выбран пост вышки и
     * страж стоит рядом с ним.
     *
     * <p>Нужно боевым голам: дежурного на вышке нельзя уводить с поста ни
     * отступлением, ни сближением с врагом — он ведёт огонь с настила.
     */
    public boolean isOnTowerDuty(ServerLevel level) {
        if (this.post == null || this.post.getType() != CampPost.Type.TOWER) {
            return false;
        }
        if (this.phase == null || CampSchedule.of(level) != this.phase) {
            return false;
        }
        return this.guardian.blockPosition().distSqr(this.post.getPos()) <= 4.0D;
    }

    /** Курс наружу от лагеря, от которого считается осмотр (для отладки и тестов). */
    public float getOutwardYaw() {
        return this.outwardYaw;
    }

    /**
     * Можно ли доводить стража в клетку поста напрямую.
     *
     * <p>Доводка идёт мимо pathfinder и не умеет обходить препятствия и
     * подниматься. Если пост на другом уровне или между стражем и постом
     * стена, она только толкает его в преграду — тогда путь ведёт навигация.
     */
    /**
     * Один шаг в клетку поста, когда доводка не доходит.
     *
     * <p>Пост у калитки стоит наискосок от створа: MoveControl ведёт туда по
     * диагонали, упирается в раму, а радиус прибытия ({@link #ARRIVE_SQR},
     * 1.5²) считает диагональ ({@code √2}) прибытием — страж навсегда остаётся
     * прямо перед калиткой. Шаг снимает это. Если клетка поста занята, встаём
     * сбоку от неё, но не в створе.
     *
     * @return {@code true}, если тело уже переставлено
     */
    private boolean stepIntoPost() {
        if (this.canEnter(this.post.getPos())) {
            this.enter(this.post.getPos());
            return true;
        }
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos cell = this.post.getPos().relative(side);
            if (this.canEnter(cell)) {
                this.arrived = true;
                this.inCellOnArrival = false;
                this.enter(cell);
                return true;
            }
        }
        return false;
    }

    /** В клетку можно встать с текущей высоты: опора под ней, пусто в ней и над ней. */
    private boolean canEnter(BlockPos cell) {
        if (Math.abs(cell.getY() - this.guardian.getY()) > 0.75D) {
            return false;
        }
        if (!(this.guardian.level() instanceof ServerLevel level)) {
            return false;
        }
        if (!level.getBlockState(cell.below()).isFaceSturdy(level, cell.below(), Direction.UP)) {
            return false;
        }
        return level.getBlockState(cell).getCollisionShape(level, cell).isEmpty()
                && level.getBlockState(cell.above()).getCollisionShape(level, cell.above()).isEmpty();
    }

    /** Ставит тело в центр клетки без пути: один шаг, без ускорения и падения. */
    private void enter(BlockPos cell) {
        this.guardian.getNavigation().stop();
        this.guardian.setPos(cell.getX() + 0.5D, cell.getY(), cell.getZ() + 0.5D);
        this.guardian.setDeltaMovement(Vec3.ZERO);
    }

    private boolean nudgeUsable() {
        if (this.guardian.blockPosition().getY() != this.post.getPos().getY()) {
            return false;
        }
        if (!(this.guardian.level() instanceof ServerLevel level)) {
            return false;
        }
        Vec3 from = new Vec3(this.guardian.getX(), this.guardian.getY() + 0.5D, this.guardian.getZ());
        Vec3 to = this.postVec.add(0.0D, 0.5D, 0.0D);
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, this.guardian)).getType() == HitResult.Type.MISS;
    }

    /**
     * Уход с поста: снимаем удержание корпуса и маршрут.
     *
     * <p>Иначе флаг «смотреть наружу» оставался у сущности, и боевым голам
     * приходилось перебивать его самим — со стороны страж выглядел так, будто
     * не хочет покидать пост.
     */
    @Override
    public void stop() {
        this.guardian.clearStrafeInput();
        this.guardian.getNavigation().stop();
        this.arrived = false;
        this.facingSettled = false;
        this.descending = false;
        this.gateDutyDescentRequested = false;
        this.nudgeTicks = 0;
    }

    private void walkToPost() {
        BlockPos target = this.post.getPos();
        if (this.guardian.level() instanceof ServerLevel level) {
            BlockPos gate = this.gateToCross(level);
            if (gate != null) {
                // Створка закрыта, а пост за ней: сначала к калитке, иначе
                // pathfinder не строит маршрут сквозь дверь и страж стоит на
                // месте. Целимся в клетку со своей стороны створа: сама дверь
                // для пути непроходима, пока закрыта.
                if (CampGateAccess.isGate(level, gate)
                        && this.guardian.blockPosition().distSqr(gate) <= GATE_REACH_SQR) {
                    // Створку страж открывает сам: иначе он стоит перед ней и
                    // ждёт, пока дверь откроет кто-то другой. Закрывает он её
                    // уже изнутри — это делает лагерь, когда двор пуст.
                    CampGateAccess.setOpen(level, gate, true);
                }
                Direction outward = CampGateAccess.facing(level, gate);
                target = beyondGate(gate, outward, this.guardian.blockPosition())
                        ? gate.relative(outward) : gate.relative(outward.getOpposite());
            }
        }
        // Смена цели (створка открылась — идём уже к посту) должна сбрасывать
        // маршрут сразу. Иначе navigateTo ждёт своего таймера: цель сместилась
        // на пару блоков, а страж так и стоит у калитки.
        if (!target.equals(this.navTargetCell)) {
            this.navTargetCell = target;
            this.guardian.resetNavigationTarget();
        }
        this.guardian.followPath(target.getX() + 0.5D, target.getY(), target.getZ() + 0.5D,
                GuardianTuning.NAV_BLOCKS_PER_TICK);
    }

    /**
     * Створка калитки, которую стражу нужно открыть, чтобы дойти до поста.
     *
     * <p>Пост и страж по разные стороны забора, а створка закрыта: путь к посту
     * не строится. Возвращается клетка калитки — промежуточная цель.
     *
     * @return клетка калитки или {@code null}, если переходить не надо
     */
    @Nullable
    private BlockPos gateToCross(ServerLevel level) {
        CampRecord camp = camp(level);
        if (camp == null) {
            return null;
        }
        BlockPos gate = camp.getGatePos();
        if (gate == null) {
            return null;
        }
        if (!CampGateAccess.isGate(level, gate) || CampGateAccess.isOpen(level, gate)) {
            return null;
        }
        Direction outward = CampGateAccess.facing(level, gate);
        boolean here = beyondGate(gate, outward, this.guardian.blockPosition());
        boolean there = beyondGate(gate, outward, this.post.getPos());
        return here == there ? null : gate;
    }

    /**
     * Лежит ли клетка снаружи створа.
     *
     * <p>Сторона считается по плоскости калитки, а не по двору: пост у ворот
     * стоит в двух шагах вдоль стены, и по форме двора он нередко попадает
     * «внутрь». Тогда страж считал, что переходить нечего, и не открывал
     * створку — стоял перед закрытой дверью.
     *
     * @param gate    клетка створки
     * @param outward направление наружу (оно же {@code FACING} двери)
     * @param pos     проверяемая клетка
     * @return {@code true}, если клетка по внешнюю сторону створа
     */
    private static boolean beyondGate(BlockPos gate, Direction outward, BlockPos pos) {
        int dx = pos.getX() - gate.getX();
        int dz = pos.getZ() - gate.getZ();
        return dx * outward.getStepX() + dz * outward.getStepZ() > 0;
    }

    /**
     * Запасное «стою рядом с постом» не считается, если страж с другой стороны
     * забора: у поста калитки это внутренний пятачок перед створкой.
     */
    private boolean servedFromWrongSide() {
        if (this.post.getType() != CampPost.Type.GATE) {
            return false;
        }
        Direction out = Direction.fromYRot(this.outwardYaw);
        BlockPos pos = this.guardian.blockPosition();
        int ox = pos.getX() - this.post.getPos().getX();
        int oz = pos.getZ() - this.post.getPos().getZ();
        return ox * out.getStepX() + oz * out.getStepZ() < 0;
    }

    /**
     * Подъём к посту по лестнице шаблона (настил вышки на высоте, куда
     * pathfinder не ведёт).
     *
     * <p>Порядок тот же, что у человека: дойти до колонки лестницы, влезть по
     * ней и только потом шагнуть в клетку поста. Пока страж ниже настила, каждый
     * тик держится центра колонки и подтягивается вверх; выше верхнего блока
     * лестницы — перебирается к посту через настил.
     *
     * @return {@code true}, если движение в этом тике ведёт подъём
     */
    private boolean climbToPost() {
        if (!(this.guardian.level() instanceof ServerLevel level)) {
            return false;
        }
        BlockPos postPos = this.post.getPos();
        // Уже на уровне поста и стоим на настиле — дальше обычный маршрут.
        // Колонку лестницы при этом НЕ забываем: по ней же страж будет
        // спускаться на смене, а повторный поиск с настила может не найти её.
        if (this.guardian.blockPosition().getY() >= postPos.getY() && this.guardian.onGround()) {
            return false;
        }
        if (this.ladderBase == null && !this.findLadder(level, postPos)) {
            return false;
        }
        BlockPos column = this.ladderBase;
        double dx = column.getX() + 0.5D - this.guardian.getX();
        double dz = column.getZ() + 0.5D - this.guardian.getZ();
        if (dx * dx + dz * dz > CLIMB_REACH_SQR && !this.onLadder(level)) {
            this.guardian.followPath(column.getX() + 0.5D, column.getY(), column.getZ() + 0.5D,
                    GuardianTuning.NAV_BLOCKS_PER_TICK);
            return true;
        }
        this.guardian.getNavigation().stop();
        this.guardian.resetFallDistance();
        if (this.guardian.getY() < this.ladderTop.getY() + 1.0D) {
            // В шахте: держимся центра колонки и тянем вверх.
            double rise = this.onLadder(level) ? CLIMB_RISE : 0.0D;
            this.guardian.setDeltaMovement(
                    Mth.clamp(dx * 0.3D, -CLIMB_DRIFT, CLIMB_DRIFT), rise,
                    Mth.clamp(dz * 0.3D, -CLIMB_DRIFT, CLIMB_DRIFT));
            return true;
        }
        // Вышли из шахты: перебираемся к посту и чуть держим высоту, пока под
        // ногами не окажется настил.
        Vec3 toPost = new Vec3(this.postVec.x - this.guardian.getX(), 0.0D,
                this.postVec.z - this.guardian.getZ());
        double flat = Math.sqrt(toPost.x * toPost.x + toPost.z * toPost.z);
        double drift = flat > 1.0E-3D ? CLIMB_DRIFT : 0.0D;
        double stepX = flat > 1.0E-3D ? toPost.x / flat * drift : 0.0D;
        double stepZ = flat > 1.0E-3D ? toPost.z / flat * drift : 0.0D;
        this.guardian.setDeltaMovement(stepX, this.guardian.onGround() ? 0.0D : 0.02D, stepZ);
        return true;
    }

    /**
     * Начать спуск с настила вышки по лестнице.
     *
     * <p>Без этого гол просто уступал на смене фазы, и следующий маршрут вёл
     * стража с настила напролом — он спрыгивал с вышки вместо спуска.
     */
    private boolean startDescent(ServerLevel level) {
        if (alreadyAtGroundPost(level)) return false;
        if (this.post == null || this.post.getType() != CampPost.Type.TOWER) {
            return false;
        }
        if (this.ladderBase == null && !this.findLadder(level, this.post.getPos())
                && !this.findLadder(level, this.guardian.blockPosition())) {
            // Колонку не нашли. Если страж ещё на настиле, гол НЕ уступает:
            // иначе дневной пост сразу уводит его к калитке, pathfinder не
            // строит путь вниз, и страж стоит на вышке до вечера. Спуск
            // продолжится, как только лестница найдётся (descendStep ищет её
            // повторно), а пока страж держится настила.
            if (this.guardian.getY() <= this.post.getPos().getY() - 1.2D) {
                return false;
            }
            this.descending = true;
            this.descendTicks = 0;
            this.arrived = false;
            return true;
        }
        // Уже на земле — спуска нет, гол просто уступает маршруту.
        if (this.ladderBase != null && this.guardian.getY() <= this.ladderBase.getY() + 0.8D) {
            return false;
        }
        this.descending = true;
        this.arrived = false;
        this.inCellOnArrival = false;
        this.descendTicks = 0;
        this.descendStall = 0;
        this.descendRepath = 0;
        this.descendTarget = null;
        this.descendBestY = this.guardian.getY();
        this.descendBestDistSqr = Double.MAX_VALUE;
        this.guardian.getNavigation().stop();
        return true;
    }

    /** Один тик спуска; {@code false} — страж на земле или спуск сорвался. */
    private boolean descendStep(ServerLevel level) {
        if (this.ladderBase == null) {
            // Колонку потеряли — ищем заново, но гол не бросаем: иначе страж
            // остаётся на настиле, а дневной пост уводит его к калитке.
            if (!this.findLadder(level, this.guardian.blockPosition())) {
                this.descendTicks++;
                return this.descendTicks <= DESCEND_STALL_TICKS + DESCEND_SNAP_GRACE;
            }
        }
        BlockPos column = this.ladderBase;
        this.guardian.resetFallDistance();
        double dx = column.getX() + 0.5D - this.guardian.getX();
        double dz = column.getZ() + 0.5D - this.guardian.getZ();
        double flatSqr = dx * dx + dz * dz;
        double y = this.guardian.getY();
        if (flatSqr < this.descendBestDistSqr - 1.0E-3D || y < this.descendBestY - 0.05D) {
            this.descendBestDistSqr = Math.min(this.descendBestDistSqr, flatSqr);
            this.descendBestY = Math.min(this.descendBestY, y);
            this.descendTicks = 0;
            this.descendStall = 0;
        } else {
            this.descendStall++;
        }
        if (this.descendTicks > DESCEND_STALL_TICKS + DESCEND_SNAP_GRACE) {
            // Проём не поддался даже после переноса: не держим гол.
            return false;
        }
        this.descendTicks++;
        if (this.descendStall > DESCEND_SNAP_TICKS && y > this.ladderTop.getY() + 0.05D) {
            // Настил не пускает к проёму: бочка, фонарь или перила перекрыли
            // единственный подход, а маршрут заканчивается, не дойдя. Ставим
            // стража над колонкой — это единственный перенос за спуск, зато
            // он не застревает наверху до вечера.
            this.guardian.getNavigation().stop();
            this.guardian.moveTo(column.getX() + 0.5D, this.ladderTop.getY() + 1.0D,
                    column.getZ() + 0.5D, this.guardian.getYRot(), this.guardian.getXRot());
            this.descendStall = 0;
            this.descendTicks = 0;
            this.descendBestDistSqr = Double.MAX_VALUE;
            this.descendBestY = this.guardian.getY();
            return true;
        }
        // Верхняя ступень шаблона стоит ниже настила на блок, поэтому «ещё на
        // настиле» — это ноги не ниже неё. Клетка лестницы для pathfinder не
        // проходная, и цель на ней он не берёт: до клетки у лестницы ведём
        // маршрутом (по прямой доводка упиралась в бочку и фонарь, которые
        // шаблон ставит на настил) и только над проёмом отдаём вниз.
        if (y > this.ladderTop.getY() + 0.05D && flatSqr > 0.09D) {
            BlockPos feet = this.guardian.blockPosition();
            BlockPos landing = this.descendLanding(feet.getY());
            boolean nearShaft = flatSqr <= 1.0D;
            if (!nearShaft && landing != null) {
                if (--this.descendRepath <= 0 || !landing.equals(this.descendTarget)) {
                    this.descendRepath = DESCEND_REPATH_TICKS;
                    this.descendTarget = landing;
                    this.guardian.followPath(landing.getX() + 0.5D, landing.getY(),
                            landing.getZ() + 0.5D, GuardianTuning.NAV_BLOCKS_PER_TICK);
                }
                return true;
            }
            // У шахты: тянем корпус к центру колонки, иначе настил не пускает.
            this.guardian.getNavigation().stop();
            this.stepDown(dx, dz);
            if (this.descendTicks == DESCEND_STALL_TICKS) {
                // Застрял на настиле (под ногами предмет, проход перекрыт):
                // ставим на колонку лестницы — это меньшее зло, чем застыть
                // наверху и потом сорваться с края.
                this.guardian.moveTo(column.getX() + 0.5D, this.ladderTop.getY() + 1.0D,
                        column.getZ() + 0.5D, this.guardian.getYRot(), this.guardian.getXRot());
            }
            return true;
        }
        this.guardian.getNavigation().stop();
        if (this.guardian.onGround() && y <= column.getY() + 0.2D) {
            return false;
        }
        this.stepDown(dx, dz);
        return true;
    }

    /**
     * Клетка настила рядом с колонкой лестницы: цель маршрута при спуске.
     *
     * <p>Берём сторону, ближайшую к посту, — оттуда страж и подходил к лестнице.
     */
    @Nullable
    private BlockPos descendLanding(int feetY) {
        Direction toPost = Direction.getNearest(
                this.postVec.x - (this.ladderTop.getX() + 0.5D), 0.0D,
                this.postVec.z - (this.ladderTop.getZ() + 0.5D));
        BlockPos landing = this.ladderTop.relative(toPost);
        return new BlockPos(landing.getX(), feetY, landing.getZ());
    }

    /** Тянет корпус к центру колонки и вниз: на лестнице gravity не разгоняет. */
    private void stepDown(double dx, double dz) {
        this.guardian.setDeltaMovement(
                Mth.clamp(dx * 0.3D, -CLIMB_DRIFT, CLIMB_DRIFT),
                -CLIMB_RISE,
                Mth.clamp(dz * 0.3D, -CLIMB_DRIFT, CLIMB_DRIFT));
    }

    /**
     * Ищет колонку лестницы ниже опорной клетки и не дальше трёх блоков.
     *
     * @param level  серверный уровень
     * @param origin клетка, от которой идёт поиск вниз (пост или сам страж)
     */
    private boolean findLadder(ServerLevel level, BlockPos origin) {
        for (int down = 1; down <= LADDER_SCAN_DEPTH; down++) {
            for (int dx = -LADDER_SCAN_RADIUS; dx <= LADDER_SCAN_RADIUS; dx++) {
                for (int dz = -LADDER_SCAN_RADIUS; dz <= LADDER_SCAN_RADIUS; dz++) {
                    BlockPos probe = origin.offset(dx, -down, dz);
                    if (!level.getBlockState(probe).is(BlockTags.CLIMBABLE)) {
                        continue;
                    }
                    BlockPos bottom = probe;
                    while (bottom.getY() > probe.getY() - LADDER_SCAN_DEPTH
                            && level.getBlockState(bottom.below()).is(BlockTags.CLIMBABLE)) {
                        bottom = bottom.below();
                    }
                    BlockPos top = probe;
                    while (top.getY() < this.post.getPos().getY()
                            && level.getBlockState(top.above()).is(BlockTags.CLIMBABLE)) {
                        top = top.above();
                    }
                    this.ladderBase = bottom;
                    this.ladderTop = top;
                    return true;
                }
            }
        }
        return false;
    }

    /** Лестница есть в клетке ног стража или прямо под ней. */
    private boolean onLadder(ServerLevel level) {
        BlockPos feet = this.guardian.blockPosition();
        return level.getBlockState(feet).is(BlockTags.CLIMBABLE)
                || level.getBlockState(feet.below()).is(BlockTags.CLIMBABLE);
    }

    private void forgetLadder() {
        this.ladderBase = null;
        this.ladderTop = null;
    }

    private void standOnPost() {
        this.guardian.standStill();
        // Автоповорота корпуса и головы на посту нет: доворачиваемся к внешней
        // стороне один раз, дальше страж держит курс (корпус и голова стоят).
        if (this.facingSettled) {
            return;
        }
        this.guardian.turnTowardsYaw(this.outwardYaw);
        boolean bodyDone = Math.abs(Mth.wrapDegrees(this.guardian.getYRot() - this.outwardYaw)) < 1.5F;
        boolean headDone = Math.abs(Mth.wrapDegrees(this.guardian.getYHeadRot() - this.outwardYaw)) < 2.0F;
        this.facingSettled = bodyDone && headDone;
    }

    private boolean postStillInCamp(ServerLevel level) {
        if (this.post == null) {
            return false;
        }
        CampRecord camp = camp(level);
        if (camp == null) {
            return false;
        }
        for (CampPost present : camp.getPosts()) {
            if (present.getId().equals(this.post.getId())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Пост на текущую фазу суток.
     *
     * <p>Днём — свой назначенный пост у ворот или стены; вечером — отдых;
     * ночью — вышка. На вышку страж идёт изнутри двора (пока он за забором,
     * его пост — клетка у калитки изнутри). Вечером калитку закрывает гол
     * дежурства с более высоким приоритетом.
     *
     * <p>Недостижимая вышка запоминается до конца этих суток, и тогда страж
     * остаётся на ночной клетке у калитки, а не обходит забор снаружи.
     */
    @Nullable
    private Choice preferredPost(ServerLevel level, CampRecord camp, CampSchedule current) {
        CampPost own = camp.getPostOf(this.guardian.getIdentityId());
        if (own != null && own.getType() == CampPost.Type.PATROL) {
            own = null;
        }
        if (current == CampSchedule.EVENING) {
            // Вечером страж не занимает пост: это отдельное окно отдыха.
            // Калитку закрывает CampGateDutyGoal, затем CampRestGoal ведёт
            // выбранное занятие до начала ночной смены.
            return null;
        }
        if (current == CampSchedule.NIGHT) {
            // Ночной пост — вышка, но брать её страж идёт только изнутри двора:
            // пока он за забором, дорога к настилу уводит его мимо створки, и
            // калитка остаётся открытой. Войдя, он сменит клетку у калитки на
            // вышку — canContinueToUse перезапускает гол.
            CampPost tower = towerFor(camp);
            boolean towerReady = tower != null && !towerAlreadyFailed(tower);
            if (towerReady && insideYard(camp, this.guardian.blockPosition())) {
                return new Choice(tower, false);
            }
            CampPost inside = insidePost(level, camp);
            if (inside != null) {
                return new Choice(inside, true);
            }
            if (towerReady) {
                return new Choice(tower, false);
            }
            return own == null ? null : new Choice(own, false);
        }
        if (own != null && own.getType() != CampPost.Type.TOWER) {
            return new Choice(own, false);
        }
        CampPost ground = firstGroundPost(camp);
        if (ground != null) {
            return new Choice(ground, false);
        }
        return own == null ? null : new Choice(own, false);
    }

    /**
     * Ночное место внутри двора.
     *
     * <p>Берётся первая свободная клетка на шаге от калитки к центру лагеря:
     * туда страж заходит через створку и стоит до утра. Дальше калитки он не
     * уходит — ночью страж прикрывает вход изнутри, а не обходит забор снаружи.
     */
    @Nullable
    private CampPost insidePost(ServerLevel level, CampRecord camp) {
        BlockPos gate = camp.getGatePos();
        if (gate == null) {
            return null;
        }
        BlockPos center = camp.getCenter();
        BlockPos cursor = gate;
        for (int step = 0; step <= camp.getRadius() + 1; step++) {
            BlockPos next = stepToward(cursor, center);
            if (next.equals(cursor)) {
                break;
            }
            cursor = next;
            if (insideYard(camp, cursor) && standable(level, cursor)) {
                return new CampPost(CampPost.Type.GATE, cursor, 0.0F);
            }
        }
        return null;
    }

    /** Вышка уже признана недостижимой в эти сутки: на следующую ночь пробуем снова. */
    private boolean towerAlreadyFailed(CampPost tower) {
        return tower.getId().equals(this.failedTowerId)
                && this.failedTowerPhase == CampSchedule.NIGHT
                && this.failedTowerDay == dayNumber();
    }

    /** Номер текущих суток мира. */
    private long dayNumber() {
        return this.guardian.level().getDayTime() / CampSchedule.DAY_LENGTH;
    }

    /** Один шаг от клетки к клетке: сначала по большей оси, потом по меньшей. */
    private static BlockPos stepToward(BlockPos from, BlockPos to) {
        int dx = to.getX() - from.getX();
        int dz = to.getZ() - from.getZ();
        if (Math.abs(dx) >= Math.abs(dz) && dx != 0) {
            return from.offset(Integer.signum(dx), 0, 0);
        }
        if (dz != 0) {
            return from.offset(0, 0, Integer.signum(dz));
        }
        return from;
    }

    private boolean insideYard(CampRecord camp, BlockPos pos) {
        BlockPos center = camp.getCenter();
        return CampBorder.inside(pos.getX() - center.getX(), pos.getZ() - center.getZ(),
                camp.getRadius(), 1);
    }

    private static boolean standable(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).isAir() && level.getBlockState(pos.above()).isAir();
    }

    /** Выбранный пост и признак того, что он вычислен на ходу и не лежит в лагере. */
    private record Choice(CampPost post, boolean derived) {
    }

    /** Вышка для стража: несколько вышек делятся между стражами по порядку. */
    @Nullable
    private CampPost towerFor(CampRecord camp) {
        List<CampPost> towers = new ArrayList<>();
        for (CampPost post : camp.getPosts()) {
            if (post.getType() == CampPost.Type.TOWER) {
                towers.add(post);
            }
        }
        if (towers.isEmpty()) {
            return null;
        }
        towers.sort(Comparator.comparing(post -> post.getId().toString()));
        List<UUID> guardians = new ArrayList<>(camp.getGuardianPosts().keySet());
        guardians.sort(Comparator.comparing(UUID::toString));
        int index = Math.max(0, guardians.indexOf(this.guardian.getIdentityId())) % towers.size();
        return towers.get(index);
    }

    /** Первый по порядку пост у ворот или стены. */
    @Nullable
    private static CampPost firstGroundPost(CampRecord camp) {
        List<CampPost> ground = new ArrayList<>();
        for (CampPost post : camp.getPosts()) {
            if (post.getType() == CampPost.Type.GATE || post.getType() == CampPost.Type.WALL) {
                ground.add(post);
            }
        }
        if (ground.isEmpty()) {
            return null;
        }
        ground.sort(Comparator.comparing(post -> post.getId().toString()));
        return ground.get(0);
    }

    private CampRecord camp(ServerLevel level) {
        if (this.guardian.getCampId() == null) {
            return null;
        }
        return CampManager.getCamp(level, this.guardian.getCampId());
    }

    /**
     * Курс наружу от лагеря: заданный у поста, если он есть, иначе — от центра
     * лагеря через точку поста. Так страж у стены и ворот смотрит в поле, а не
     * внутрь двора.
     */
    private static float outwardYaw(CampRecord camp, CampPost post) {
        if (post.getFacingYaw() != 0.0F) {
            return Mth.wrapDegrees(post.getFacingYaw());
        }
        Vec3 center = Vec3.atCenterOf(camp.getCenter());
        double dx = post.getPos().getX() + 0.5D - center.x;
        double dz = post.getPos().getZ() + 0.5D - center.z;
        if (dx == 0.0D && dz == 0.0D) {
            return 0.0F;
        }
        return BaseGuardianEntity.yawToTarget(dx, dz);
    }
}
