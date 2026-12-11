package com.phian404.survivalpoints.entity.ai;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.CampTents;
import com.phian404.survivalpoints.camp.block.TentBlock;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSchedule;
import com.phian404.survivalpoints.entity.BaseSurvivorEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.EnumSet;

/**
 * Вечерний отдых и ночной сон жителя лагеря.
 *
 * <p>Фаза берётся из {@link CampSchedule}: днём гол неактивен, вечером житель
 * идёт к своему месту отдыха и стоит там, ночью — ложится и спит до рассвета.
 * Просыпается сам: на рассвете фаза меняется и гол уступает прогулке, а от
 * удара житель встаёт сразу.
 *
 * <p>Место отдыха не хранится в лагере, а выводится из личности жителя:
 * детерминированный сдвиг вокруг центра лагеря, у каждого свой. Так соседи не
 * спят в одной клетке, а сохранение и загрузка ничего не теряют.
 */
public class CampRestGoal extends Goal {

    /** Насколько близко к месту отдыха считается, что житель дошёл (1.5 блока). */
    private static final double ARRIVE_SQR = 2.25D;

    /** Перестройка маршрута, если путь сбился (тики). */
    private static final int REPATH_TICKS = 20;

    /** Сколько тиков идти к месту отдыха, прежде чем остановиться на месте. */
    private static final int GATHER_TIMEOUT = 120;

    /** Радиус разброса мест отдыха вокруг центра лагеря (блоки). */
    private static final int SPREAD = 2;

    private final BaseSurvivorEntity npc;

    /** Только вечер: страж вечером отдыхает, но ночью стоит на посту. */
    private final boolean eveningOnly;

    private CampSchedule phase;
    private BlockPos spot;
    /** Якорь своей палатки: куда ложится тело и откуда выходим утром. */
    private BlockPos tent;
    private boolean arrived;
    private int repathTicks;
    private int walkingTicks;

    public CampRestGoal(BaseSurvivorEntity npc) {
        this(npc, false);
    }

    public CampRestGoal(BaseSurvivorEntity npc, boolean eveningOnly) {
        this.npc = npc;
        this.eveningOnly = eveningOnly;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (!(this.npc.level() instanceof ServerLevel level)) {
            return false;
        }
        CampSchedule current = CampSchedule.of(level);
        if (current.isWorkTime()) {
            return false;
        }
        if (this.eveningOnly && current != CampSchedule.EVENING) {
            return false;
        }
        if (this.npc.hurtTime > 0) {
            return false;
        }
        CampRecord camp = camp(level);
        if (camp == null) {
            return false;
        }
        BlockPos restSpot = restSpot(level, camp);
        if (restSpot == null) {
            return false;
        }
        this.phase = current;
        this.spot = restSpot;
        return true;
    }

    @Override
    public void start() {
        this.arrived = false;
        this.repathTicks = 0;
        this.walkingTicks = 0;
        walkToSpot();
    }

    @Override
    public boolean canContinueToUse() {
        if (!(this.npc.level() instanceof ServerLevel level)) {
            return false;
        }
        if (this.npc.hurtTime > 0) {
            return false;
        }
        return CampSchedule.of(level) == this.phase && camp(level) != null;
    }

    @Override
    public void tick() {
        this.walkingTicks++;
        if (this.arrived || this.npc.position().distanceToSqr(
                this.spot.getX() + 0.5D, this.spot.getY(), this.spot.getZ() + 0.5D) <= ARRIVE_SQR) {
            this.arrived = true;
            rest();
            return;
        }
        if (this.walkingTicks > GATHER_TIMEOUT) {
            // Не дошёл: путь перекрыт или место занято. Отдыхаем там, где стоим,
            // но не кружим по лагерю всю ночь.
            this.arrived = true;
            rest();
            return;
        }
        if (this.npc.getNavigation().isDone() && this.walkingTicks > REPATH_TICKS
                && this.npc.position().distanceToSqr(this.spot.getX() + 0.5D, this.spot.getY(),
                        this.spot.getZ() + 0.5D) <= 16.0D) {
            // Место занято или путь упёрся: уже стоим в кругу отдыхающих —
            // ложимся рядом, а не ждём у моря погоды.
            this.arrived = true;
            rest();
            return;
        }
        if (--this.repathTicks <= 0) {
            this.repathTicks = REPATH_TICKS;
            walkToSpot();
        }
    }

    @Override
    public void stop() {
        this.npc.getNavigation().stop();
        if (this.npc.getPose() == Pose.SLEEPING) {
            // Просыпаемся на клетке входа, то есть перед палаткой. Тело спало
            // внутри якоря, а якорь — целая клетка коллизии: оставленный там
            // житель стоит в полотне и не выходит наружу.
            wakeUpOutside();
            this.npc.setPose(Pose.STANDING);
        }
        this.npc.noPhysics = false;
        this.npc.setNoGravity(false);
        this.npc.setSleepFacing(null);
    }

    /**
     * Ставит проснувшегося на клетку входа своей палатки.
     *
     * <p>Клетка входа берётся по {@code FACING} якоря — это первая клетка снаружи
     * полотна. Если её занял сосед или предмет, берём следующую по тому же
     * направлению: важнее оказаться снаружи, чем точно у створки.
     */
    private void wakeUpOutside() {
        BlockPos bed = this.tent;
        if (bed == null || !(this.npc.level() instanceof ServerLevel level)) {
            return;
        }
        BlockPos entrance = CampTents.entrance(level, bed);
        if (entrance == null) {
            return;
        }
        BlockPos target = entrance;
        if (!free(level, target)) {
            target = entrance.relative(level.getBlockState(bed).getValue(TentBlock.FACING));
        }
        this.npc.setPos(target.getX() + 0.5D, target.getY(), target.getZ() + 0.5D);
    }

    /** Клетка свободна под тело: пусто в ней и над ней. */
    private static boolean free(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
                && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty();
    }

    /** Место отдыха этого жителя (для отладки и тестов). */
    @Nullable
    public BlockPos getSpot() {
        return this.spot;
    }

    /** Спит ли житель уже сейчас (для отладки и тестов). */
    public boolean isSleeping() {
        return this.arrived && this.phase == CampSchedule.NIGHT;
    }

    private void rest() {
        this.npc.getNavigation().stop();
        if (this.phase == CampSchedule.NIGHT && !this.eveningOnly) {
            // Тело ложится в палатке, даже если дошёл только до входа.
            BlockPos bed = this.tent != null ? this.tent : this.spot;
            BlockState state = this.npc.level().getBlockState(bed);
            boolean inTent = state.getBlock() instanceof TentBlock;
            Direction facing = inTent ? state.getValue(TentBlock.FACING) : Direction.NORTH;
            // Голова к задней стенке палатки, ноги к входу: тело вдоль оси палатки.
            Direction sleepFacing = inTent ? facing.getOpposite() : null;
            // Тело ложится на матрас и стоит по центру палатки: 2 px в сторону
            // задней стенки, иначе голова и плечи выходят за вход.
            double shift = inTent ? -8.0D / 16.0D : 0.0D;
            this.npc.setNoGravity(true);
            // Полотно палатки сплошное: с включённой физикой тело выдавливало бы
            // из палатки, а прижатое к стене — било удушьем. Спящий не двигается,
            // поэтому физику на ночь выключаем и включаем обратно в stop().
            this.npc.noPhysics = true;
            this.npc.setPos(bed.getX() + 0.5D + facing.getStepX() * shift,
                    bed.getY() + 2.0D / 16.0D,
                    bed.getZ() + 0.5D + facing.getStepZ() * shift);
            if (sleepFacing != null) {
                // Ванильный рендер поворачивает спящее тело по yBodyRot, а не по yRot.
                float yaw = sleepFacing.toYRot();
                this.npc.setYRot(yaw);
                this.npc.setYHeadRot(yaw);
                this.npc.yBodyRot = yaw;
                this.npc.yBodyRotO = yaw;
            }
            this.npc.setSleepFacing(sleepFacing);
            this.npc.setPose(Pose.SLEEPING);
            this.npc.setDeltaMovement(0.0D, 0.0D, 0.0D);
        } else {
            this.npc.noPhysics = false;
            this.npc.setNoGravity(false);
            this.npc.setSleepFacing(null);
            if (this.npc.getPose() == Pose.SLEEPING) {
                this.npc.setPose(Pose.STANDING);
            }
        }
    }

    private void walkToSpot() {
        this.npc.getNavigation().moveTo(this.spot.getX() + 0.5D, this.spot.getY(),
                this.spot.getZ() + 0.5D, 1.0D);
    }

    @Nullable
    private CampRecord camp(ServerLevel level) {
        if (this.npc.getCampId() == null) {
            return null;
        }
        return CampManager.getCamp(level, this.npc.getCampId());
    }

    /**
     * Своё место отдыха: детерминированный сдвиг вокруг центра лагеря, у
     * каждого жителя свой. Первая подходящая клетка из нескольких попыток.
     */
    @Nullable
    private BlockPos restSpot(ServerLevel level, CampRecord camp) {
        // Своя палатка важнее любой точки во дворе: житель спит в ней.
        BlockPos tent = CampTents.tentFor(level, camp, this.npc.getIdentityId());
        if (tent == null) {
            // Житель мог появиться раньше расстановки палаток: добираем на месте.
            CampTents.assign(level, camp, this.npc.getIdentityId());
            tent = CampTents.tentFor(level, camp, this.npc.getIdentityId());
        }
        if (tent != null) {
            // Ложимся в палатке, но идём ко входу: под полотном сплошная
            // коллизия, шагнуть туда нельзя, а вход — соседняя клетка следа.
            this.tent = tent;
            BlockPos entrance = CampTents.entrance(level, tent);
            return entrance != null ? entrance : tent;
        }
        this.tent = null;
        BlockPos center = camp.getCenter();
        long seed = this.npc.getIdentityId().getLeastSignificantBits();
        for (int attempt = 0; attempt < 9; attempt++) {
            long hash = seed + attempt * 0x9E3779B97F4A7C15L;
            int dx = (int) Math.floorMod(hash, SPREAD * 2 + 1L) - SPREAD;
            int dz = (int) Math.floorMod(hash >> 8, SPREAD * 2 + 1L) - SPREAD;
            BlockPos candidate = center.offset(dx, 0, dz);
            BlockPos standable = standableCell(level, candidate, camp);
            if (standable != null) {
                return standable;
            }
        }
        return standableCell(level, center, camp);
    }

    /** Клетка, из которой можно лечь: свободны ноги и голова, под ними опора. */
    @Nullable
    private static BlockPos standableCell(ServerLevel level, BlockPos around, CampRecord camp) {
        for (int dy = 2; dy >= -2; dy--) {
            BlockPos pos = around.offset(0, dy, 0);
            // Место отдыха — только внутри двора за забором: круг лагеря шире
            // двора, и по нему страж «отдыхал» снаружи у калитки.
            if (!camp.isInsideCourtyard(pos)) {
                continue;
            }
            BlockState feet = level.getBlockState(pos);
            BlockState head = level.getBlockState(pos.above());
            if (feet.blocksMotion() || head.blocksMotion()
                    || !feet.getFluidState().isEmpty() || !head.getFluidState().isEmpty()) {
                continue;
            }
            if (level.getBlockState(pos.below()).blocksMotion()) {
                return pos;
            }
        }
        return null;
    }
}
