package com.phian404.survivalpoints.entity.ai;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.gate.CampGateManager;
import com.phian404.survivalpoints.camp.layout.CampBorder;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.BaseSurvivorEntity;
import com.phian404.survivalpoints.entity.ai.task.NpcTask;
import com.phian404.survivalpoints.entity.ai.task.NpcTaskController;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Подойти к калитке и переключить створку.
 *
 * <p>Задача приходит от {@link CampGateManager}: житель берёт её сам, когда
 * створка расходится с расписанием. Гол не решает, кому идти — это уже сделано
 * резервацией, поэтому к калитке идёт ровно один житель.
 *
 * <p>Створка переключается тем же {@link DoorBlock#setOpen}, что и по клику
 * игрока. Перед этим гол ждёт, пока проём освободится: закрывать дверь на
 * стоящем в ней жителе нельзя.
 */
public final class CampGateDutyGoal extends Goal {

    private static final double SPEED = 1.0D;
    /** Допуск прибытия: pathfinder часто останавливается на диагональной клетке. */
    private static final double ARRIVE_SQR = 2.25D;
    private static final int ARRIVE_DY = 1;
    private static final int MOVE_TIMEOUT = 300;
    private static final int REPATH_INTERVAL = 10;
    /** Сколько тиков стоять у створки, прежде чем тянуться к ней. */
    private static final int ACT_TICKS = 5;
    /** Сколько ещё ждать освобождения проёма, прежде чем уступить другому. */
    private static final int ACT_WAIT_MAX = 400;

    /** Через сколько тиков после замаха рукой створка переключается. */
    private static final int SWING_DELAY = 3;

    /** Скорость доворота корпуса к калитке, градусов за тик. */
    private static final float FACE_STEP = 12.0F;

    private final BaseSurvivorEntity npc;

    @Nullable
    private CampGateManager manager;
    @Nullable
    private NpcTask task;
    @Nullable
    private BlockPos approach;
    @Nullable
    private BlockPos campCenter;
    private int campRadius;
    private boolean opening;
    private int moveTicks;
    private int repathIn;
    private int actTicks;
    /** Остаток замаха: рука уже поднята, створка ещё не переключена. */
    private int swingTicks;
    /** Оружие убрано на время вечернего этапа входа через калитку. */
    private boolean eveningWanderHolster;

    public CampGateDutyGoal(BaseSurvivorEntity npc) {
        this.npc = npc;
        setFlags(java.util.EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        ServerLevel level = serverLevel();
        if (level == null || this.npc.getTarget() != null) {
            return false;
        }
        if (this.npc instanceof BaseGuardianEntity guardian
                && guardian.isEveningRestSelected()
                && !guardian.isEveningRestWandering()) {
            // Сон и костёр не должны прерываться обслуживанием калитки.
            // Для режима WANDER закрытие калитки — обязательный первый этап:
            // страж входит через открытую створку, закрывает её изнутри,
            // после чего запускается ограниченная прогулка по двору.
            return false;
        }
        if (this.npc instanceof BaseGuardianEntity guardian && guardian.isLeavingTower()) {
            // Страж ещё на настиле после смены фазы: сначала спуск по лестнице,
            // иначе гол тянет его к воротам напролом и он падает с края.
            return false;
        }
        UUID campId = this.npc.getCampId();
        if (campId == null) {
            return false;
        }
        CampRecord record = CampManager.getCamp(level, campId);
        if (record == null || record.getGatePos() == null) {
            return false;
        }
        CampGateManager gate = CampManager.gateManager(record);
        NpcTask offered = gate.take(record, this.npc, level.getGameTime());
        if (offered == null) {
            return false;
        }
        BlockPos cell = approachCell(level, record, record.getGatePos());
        if (cell == null) {
            gate.release(offered);
            return false;
        }
        NpcTaskController controller = CampManager.taskController(this.npc.getIdentityId());
        if (!controller.tryStart(offered, () -> gate.release(offered))) {
            gate.release(offered);
            return false;
        }
        this.manager = gate;
        this.task = offered;
        this.approach = cell;
        this.campCenter = record.getCenter();
        this.campRadius = record.getRadius();
        this.opening = CampGateManager.TYPE_OPEN.equals(offered.getType());
        this.moveTicks = 0;
        this.repathIn = 0;
        this.actTicks = 0;
        return true;
    }

    /** Клетка подхода к створке, выбранная для текущей задачи (диагностика/GameTest). */
    @Nullable
    public BlockPos getApproach() {
        return this.approach;
    }

    @Override
    public boolean canContinueToUse() {
        if (this.task == null || this.manager == null) {
            return false;
        }
        if (this.npc instanceof BaseGuardianEntity guardian
                && guardian.isEveningRestSelected()
                && !guardian.isEveningRestWandering()) {
            return false;
        }
        NpcTaskController controller = CampManager.taskController(this.npc.getIdentityId());
        // Задачу могли снять при смене роли или забрать под бой.
        return controller.current() == this.task && this.manager.isCurrent(this.task.getId());
    }

    @Override
    public void start() {
        this.moveTicks = 0;
        this.repathIn = 0;
        this.actTicks = 0;
        this.swingTicks = 0;
        this.eveningWanderHolster = this.npc instanceof BaseGuardianEntity guardian
                && guardian.isEveningRestWandering();
        if (this.eveningWanderHolster) {
            this.npc.setWeaponHolstered(true);
        }
        goTo();
    }

    @Override
    public void tick() {
        if (this.task == null || this.approach == null) {
            return;
        }
        ServerLevel level = serverLevel();
        if (level == null) {
            return;
        }
        BlockPos gatePos = this.task.getTarget();
        if (gatePos == null) {
            abandon();
            return;
        }
        BlockState state = level.getBlockState(gatePos);
        if (!(state.getBlock() instanceof DoorBlock door)) {
            abandon();
            return;
        }
        if (state.getValue(DoorBlock.OPEN) == this.opening) {
            // Кто-то уже переключил створку — задача выполнена.
            succeed();
            return;
        }

        if (!arrived()) {
            this.moveTicks++;
            if (this.moveTicks > MOVE_TIMEOUT) {
                fail(level);
                return;
            }
            if (--this.repathIn <= 0) {
                this.repathIn = REPATH_INTERVAL;
                goTo();
            }
            if (this.npc.blockPosition().distSqr(this.approach) <= 9
                    && level.getBlockState(gatePos).getValue(DoorBlock.OPEN)) {
                // Створка открыта, и клетка подхода рядом: идём прямо через
                // проём, иначе pathfinder уводит вокруг лагеря.
                this.npc.getMoveControl().setWantedPosition(this.approach.getX() + 0.5D,
                        this.approach.getY(), this.approach.getZ() + 0.5D, 1.0D);
            }
            return;
        }

        this.npc.getNavigation().stop();
        faceGate(gatePos);
        this.actTicks++;
        if (this.actTicks < ACT_TICKS) {
            return;
        }
        if (this.actTicks > ACT_WAIT_MAX) {
            fail(level);
            return;
        }
        if (!doorwayClear(level, gatePos)) {
            return;
        }
        if (this.swingTicks == 0) {
            // Замах руки — то же движение, что у игрока по ПКМ. Створка
            // переключается на пике замаха, а не мгновенно: со стороны видно,
            // что дверь открыл именно житель.
            this.npc.swing(InteractionHand.MAIN_HAND);
            this.swingTicks = SWING_DELAY;
            return;
        }
        if (--this.swingTicks > 0) {
            return;
        }
        door.setOpen(null, level, state, gatePos, this.opening);
        succeed();
    }

    @Override
    public void stop() {
        if (this.task != null) {
            // Гол прервали (бой, смена роли): резервацию снимаем, работу нет.
            CampManager.taskController(this.npc.getIdentityId()).complete();
        }
        this.npc.getNavigation().stop();
        this.npc.releaseGaze();
        if (this.eveningWanderHolster
                && (this.npc.getTarget() != null
                || !(this.npc instanceof BaseGuardianEntity guardian)
                || !guardian.isEveningRestWandering())) {
            this.npc.setWeaponHolstered(false);
        }
        this.eveningWanderHolster = false;
        forget();
    }

    private void succeed() {
        ServerLevel level = serverLevel();
        if (level != null) {
            // Калитка — тоже работа: вечером исполнявший её житель отдыхает.
            this.npc.markWorkToday(level);
        }
        if (this.task != null) {
            CampManager.taskController(this.npc.getIdentityId()).complete();
            if (this.manager != null) {
                this.manager.complete(this.task);
            }
        }
        forget();
    }

    private void fail(ServerLevel level) {
        if (this.task != null) {
            // Сначала отказ, потом завершение: complete() снимает исполнителя
            // через release(), и markFailed уже не увидел бы, кому отказано.
            if (this.manager != null) {
                this.manager.markFailed(this.task, level.getGameTime());
            }
            CampManager.taskController(this.npc.getIdentityId()).complete();
        }
        forget();
    }

    private void abandon() {
        if (this.task != null) {
            CampManager.taskController(this.npc.getIdentityId()).complete();
        }
        forget();
    }

    private void forget() {
        this.manager = null;
        this.task = null;
        this.approach = null;
        this.campCenter = null;
        this.campRadius = 0;
        this.moveTicks = 0;
        this.repathIn = 0;
        this.actTicks = 0;
        this.swingTicks = 0;
    }

    /**
     * Развернуть корпус и голову к створке.
     *
     * <p>Житель не просто «смотрит» на дверь: корпус доворачивается шагом
     * {@link #FACE_STEP}, а взгляд ведёт сущность, иначе голова дёргалась бы
     * между тиками AI. Перед замахом рукой он уже стоит лицом к калитке.
     */
    private void faceGate(BlockPos gatePos) {
        double dx = gatePos.getX() + 0.5D - this.npc.getX();
        double dz = gatePos.getZ() + 0.5D - this.npc.getZ();
        if (dx * dx + dz * dz < 1.0E-4D) {
            return;
        }
        float yaw = BaseGuardianEntity.yawToTarget(dx, dz);
        float body = Mth.approachDegrees(this.npc.getYRot(), yaw, FACE_STEP);
        this.npc.setYRot(body);
        this.npc.yBodyRot = body;
        this.npc.aimGaze(gatePos.getX() + 0.5D, gatePos.getY() + 1.0D, gatePos.getZ() + 0.5D);
    }

    private boolean goTo() {
        BlockPos cell = this.approach;
        if (cell == null) {
            return false;
        }
        double x = cell.getX() + 0.5D;
        double z = cell.getZ() + 0.5D;
        if (this.npc.getNavigation().moveTo(x, cell.getY(), z, SPEED)) {
            return true;
        }
        // Pathfinder иногда не строит маршрут к клетке у створки (дверь рядом),
        // поэтому шагаем напрямую — как страж, которого доводят до клетки поста.
        this.npc.getMoveControl().setWantedPosition(x, cell.getY(), z, SPEED);
        return true;
    }

    private boolean arrived() {
        BlockPos cell = this.approach;
        if (cell == null) {
            return false;
        }
        BlockPos pos = this.npc.blockPosition();
        if (!this.opening && !insideYard(pos)) {
            // Закрываем только изнутри двора: снаружи радиус ARRIVE_SQR накрывал
            // и клетку за проёмом, страж у ворот закрывал створку из-за забора
            // и запирал себя снаружи.
            return false;
        }
        BlockPos gate = this.task.getTarget();
        if (!this.opening && gate != null && doorwayIntersectsAt(pos, gate)) {
            // Створку не закрываем, пока корпус хоть краем в её клетке:
            // проверка по клетке под ногами такое не ловила, закрытая
            // дверь запирала стража, и до ночного поста он не доходил.
            return false;
        }
        double dx = cell.getX() - pos.getX();
        double dz = cell.getZ() - pos.getZ();
        return dx * dx + dz * dz <= ARRIVE_SQR && Math.abs(cell.getY() - pos.getY()) <= ARRIVE_DY;
    }

    /** Стоим внутри двора, а не за забором у проёма. */
    private boolean insideYard(BlockPos pos) {
        BlockPos center = this.campCenter;
        if (center == null) {
            return false;
        }
        return CampBorder.inside(pos.getX() - center.getX(), pos.getZ() - center.getZ(),
                this.campRadius, 1);
    }

    /** Проём свободен: никто, кроме нас, не стоит в створке. */
    private boolean doorwayClear(ServerLevel level, BlockPos gatePos) {
        AABB box = new AABB(
                gatePos.getX(), gatePos.getY(), gatePos.getZ(),
                gatePos.getX() + 1.0D, gatePos.getY() + 2.0D, gatePos.getZ() + 1.0D)
                .inflate(0.05D);
        for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (entity != this.npc && entity.isAlive()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Клетка перед створкой со стороны двора.
     *
     * <p>{@code FACING} створки смотрит наружу: её ставит генератор тем же
     * направлением, куда смотрит пост стража снаружи. Открытая створка
     * занимает клетку у проёма, поэтому если она занята — отступаем на клетку
     * внутрь.
     */
    @Nullable
    private BlockPos approachCell(ServerLevel level, CampRecord record, BlockPos gatePos) {
        BlockState state = level.getBlockState(gatePos);
        if (!(state.getBlock() instanceof DoorBlock)) {
            return null;
        }
        Direction inside = state.getValue(DoorBlock.FACING).getOpposite();
        Direction outside = inside.getOpposite();
        BlockPos insideCell = gatePos.relative(inside);
        BlockPos outsideCell = gatePos.relative(outside);
        BlockPos pos = this.npc.blockPosition();
        if (!this.opening) {
            // Закрываем изнутри. Соседняя с дверью клетка часто не подходит:
            // хитбокс моба заходит в AABB створки, поэтому arrived() никогда
            // не подтверждает прибытие. Ищем ближайшую безопасную клетку глубже
            // во дворе, из которой весь хитбокс уже не пересекает проём.
            for (int depth = 0; depth <= Math.min(record.getRadius() + 1, 4); depth++) {
                BlockPos candidate = insideCell.relative(inside, depth);
                if (record.isInsideCourtyard(candidate)
                        && isFree(level, candidate)
                        && !doorwayIntersectsAt(candidate, gatePos)) {
                    return candidate;
                }
            }
            return null;
        }
        boolean nearInside = pos.distSqr(insideCell) <= pos.distSqr(outsideCell);
        BlockPos near = nearInside ? insideCell : outsideCell;
        if (isFree(level, near)) {
            return near;
        }
        BlockPos far = nearInside ? outsideCell : insideCell;
        if (isFree(level, far)) {
            return far;
        }
        BlockPos deeper = near.relative(nearInside ? inside : outside);
        return isFree(level, deeper) ? deeper : null;
    }

    /** Проверяет коллизию полного хитбокса NPC в целевой клетке. */
    private boolean isFree(ServerLevel level, BlockPos pos) {
        AABB target = this.npc.getBoundingBox().move(
                pos.getX() + 0.5D - this.npc.getX(),
                pos.getY() - this.npc.getY(),
                pos.getZ() + 0.5D - this.npc.getZ());
        return level.noCollision(this.npc, target);
    }

    /** Пересекает ли хитбокс NPC створку в указанной клетке. */
    private boolean doorwayIntersectsAt(BlockPos cell, BlockPos gatePos) {
        AABB leaf = new AABB(gatePos.getX(), gatePos.getY(), gatePos.getZ(),
                gatePos.getX() + 1.0D, gatePos.getY() + 2.0D, gatePos.getZ() + 1.0D)
                // Небольшой горизонтальный запас учитывает выступающие плечи/хитбокс:
                // соседняя клетка вплотную к створке не считается безопасной.
                .inflate(0.3D, 0.05D, 0.3D);
        AABB target = this.npc.getBoundingBox().move(
                cell.getX() + 0.5D - this.npc.getX(),
                cell.getY() - this.npc.getY(),
                cell.getZ() + 0.5D - this.npc.getZ());
        return leaf.intersects(target);
    }

    @Nullable
    private ServerLevel serverLevel() {
        return this.npc.level() instanceof ServerLevel level ? level : null;
    }
}
