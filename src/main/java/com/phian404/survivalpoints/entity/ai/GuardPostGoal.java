package com.phian404.survivalpoints.entity.ai;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.layout.CampBorder;
import com.phian404.survivalpoints.camp.model.CampPost;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSchedule;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.config.GuardianFeatureFlags;
import com.phian404.survivalpoints.config.GuardianTuning;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.ClipContext;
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

    /** Половина сектора осмотра у стены и ворот (градусы). */
    private static final float SCAN_AMPLITUDE = 20.0F;

    /** Период полного прохода сектора туда и обратно (тики). */
    private static final float SCAN_PERIOD = 140.0F;

    /** Скорость оборота на башне (градусы за тик): полный круг примерно за 47 с. */
    private static final float TOWER_SPIN_SPEED = 0.3F;

    private final BaseGuardianEntity guardian;

    private CampPost post;
    private CampSchedule phase;
    private Vec3 postVec = Vec3.ZERO;
    private float outwardYaw;
    private boolean arrived;
    /** Пост вычислен на ходу (двор у ворот), поэтому его нет в списке постов лагеря. */
    private boolean derived;
    /** Вышка, до которой дойти не удалось: второй раз за ту же ночь не пробуем. */
    @Nullable
    private UUID failedTowerId;
    private CampSchedule failedTowerPhase;
    /** {@code arrived} получен стоя в клетке поста, а не запасным «рядом». */
    private boolean inCellOnArrival;
    private boolean abandoned;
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
        this.abandoned = false;
        this.repathTicks = 0;
        this.nudgeTicks = 0;
        this.bestDistSqr = Double.MAX_VALUE;
        this.lastProgressTick = this.guardian.tickCount;
        // Цель прошлого голa (пост, бой, калитка) глушит первый маршрут:
        // navigateTo считает её «не сдвинувшейся» и не строит путь.
        this.guardian.resetNavigationTarget();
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
        if (current != this.phase) {
            return false;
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
        if (this.arrived) {
            // В клетку страж встал сам — если его оттуда сдвинули (толкнули,
            // бой, предмет под ногами), служба «рядом с постом» не считается:
            // возвращаемся и встаём снова. Иначе он так и стоит в соседней
            // клетке, а гол считает его на посту.
            if (!this.inCellOnArrival || this.guardian.blockPosition().equals(this.post.getPos())) {
                this.standOnPost();
                return;
            }
            this.arrived = false;
            this.inCellOnArrival = false;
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
        if (this.guardian.onGround() && distSqr <= NUDGE_RANGE_SQR && this.nudgeUsable()) {
            this.nudgeTicks++;
            if (this.nudgeTicks <= NUDGE_MAX) {
                this.guardian.getNavigation().stop();
                this.guardian.getMoveControl().setWantedPosition(
                        this.post.getPos().getX() + 0.5D, this.post.getPos().getY(),
                        this.post.getPos().getZ() + 0.5D, GuardianTuning.NAV_SPEED);
                return;
            }
            // В клетку довести не удалось (проход занят, подъём): стоим рядом
            // с постом — это лучше, чем бесконечно биться в препятствие.
            if (distSqr <= ARRIVE_SQR) {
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
            if (distSqr <= STALL_FALLBACK_SQR) {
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
        this.nudgeTicks = 0;
    }

    private void walkToPost() {
        this.guardian.followPath(this.postVec.x, this.postVec.y, this.postVec.z,
                GuardianTuning.NAV_BLOCKS_PER_TICK);
    }

    private void standOnPost() {
        this.guardian.standStill();
        this.guardian.turnTowardsYaw(this.scanYaw());
    }

    private float scanYaw() {
        if (this.post.getType() == CampPost.Type.TOWER) {
            return Mth.wrapDegrees(this.outwardYaw + this.guardian.tickCount * TOWER_SPIN_SPEED);
        }
        float phase = (this.guardian.tickCount % (int) SCAN_PERIOD) / SCAN_PERIOD * Mth.TWO_PI;
        return Mth.wrapDegrees(this.outwardYaw + Mth.sin(phase) * SCAN_AMPLITUDE);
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
     * <p>Днём — свой назначенный пост у ворот или стены; ночью — вышка, но
     * заходить на неё страж идёт изнутри двора (пока он за забором, его пост —
     * клетка у калитки изнутри); вечером постов нет — стража отдыхает.
     *
     * <p>Недостижимая вышка запоминается до конца фазы, и тогда страж остаётся
     * на ночной клетке у калитки, а не обходит забор снаружи.
     */
    @Nullable
    private Choice preferredPost(ServerLevel level, CampRecord camp, CampSchedule current) {
        if (current == CampSchedule.EVENING) {
            return null;
        }
        CampPost own = camp.getPostOf(this.guardian.getIdentityId());
        if (own != null && own.getType() == CampPost.Type.PATROL) {
            own = null;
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

    /** Вышка уже признана недостижимой на этой фазе суток. */
    private boolean towerAlreadyFailed(CampPost tower) {
        return tower.getId().equals(this.failedTowerId) && this.failedTowerPhase == CampSchedule.NIGHT;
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
