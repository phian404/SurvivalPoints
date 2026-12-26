package com.phian404.survivalpoints.entity.ai;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.CampTents;
import com.phian404.survivalpoints.camp.block.TentBlock;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSchedule;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.BaseSurvivorEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/**
 * Вечерний отдых и ночной сон жителя лагеря.
 *
 * <p>Каждый вечер жители и страж выбирают прогулку, сон или костёр.
 * Прогулкой управляет CampWanderGoal. Ночью жители спят, страж идёт на пост.
 *
 * <p>Место отдыха не хранится в лагере, а выводится из личности жителя:
 * детерминированный сдвиг вокруг центра лагеря, у каждого свой. Так соседи не
 * спят в одной клетке, а сохранение и загрузка ничего не теряют.
 */
public class CampRestGoal extends Goal {

    /** Вечернее занятие жителя или стража. */
    public enum Mode {
        /** Лечь в своей палатке. */
        TENT,
        /** Сесть рядом с костром и смотреть на огонь. */
        CAMPFIRE,
        /** Обычная прогулка по лагерю вместо отдельного места отдыха. */
        WANDER
    }

    /** Насколько близко к месту отдыха считается, что житель дошёл (1.5 блока). */
    private static final double ARRIVE_SQR = 2.25D;

    /** Перестройка маршрута, если путь сбился (тики). */
    private static final int REPATH_TICKS = 20;

    /** Сколько тиков стоять на месте, прежде чем лечь там, где встал. */
    private static final int GATHER_TIMEOUT = 80;

    /** Радиус разброса мест отдыха вокруг центра лагеря (блоки). */
    private static final int SPREAD = 2;

    /** Как далеко от центра искать костёр. */
    private static final int FIRE_SEARCH = 4;

    /** Максимальный разброс пробуждения после рассвета: 15 игровых минут. */
    private static final int WAKE_DELAY_MAX_TICKS = 15 * 20;

    private final BaseSurvivorEntity npc;

    /** Только вечер: страж вечером отдыхает, но ночью стоит на посту. */
    private final boolean eveningOnly;

    /** Принудительный выбор занятия — отладка и GameTest. */
    @Nullable
    private Mode forcedMode;

    @Nullable
    private Mode mode;
    /** Сутки, на которые выбран {@link #mode}, чтобы выбор не дёргался каждый тик. */
    private long modeDay = Long.MIN_VALUE;

    private CampSchedule phase;
    private BlockPos spot;
    /** Якорь своей палатки: куда ложится тело и откуда выходим утром. */
    private BlockPos tent;
    @Nullable
    private BlockPos firePos;
    /** Клетка рядом с костром, куда садится страж. */
    @Nullable
    private BlockPos seat;
    private boolean seated;
    /** Убирал ли этот конкретный экземпляр Goal оружие стража. */
    private boolean weaponHolsteredByThisGoal;
    private boolean arrived;
    private int repathTicks;
    private int walkingTicks;
    /** Тики без сдвига: путь упёрся, дальше ждать бессмысленно. */
    private int stallTicks;
    /** Индивидуальная задержка пробуждения после рассвета, в игровых тиках. */
    private int wakeDelayTicks;
    private double bestDistance;

    public CampRestGoal(BaseSurvivorEntity npc) {
        this(npc, false);
    }

    public CampRestGoal(BaseSurvivorEntity npc, boolean eveningOnly) {
        this.npc = npc;
        this.eveningOnly = eveningOnly;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    /** Выбор занятия на вечер (для отладки и тестов). */
    @Nullable
    public Mode getMode() {
        return this.mode;
    }

    /** Задать занятие стража вместо случайного; {@code null} — вернуть случайный выбор. */
    public void forceMode(@Nullable Mode mode) {
        this.forcedMode = mode;
    }

    /** Костёр, у которого сидит страж (для отладки и тестов). */
    @Nullable
    public BlockPos getFirePos() {
        return this.firePos;
    }

    /** Сидит ли страж сейчас у костра. */
    public boolean isRestSitting() {
        return this.seated && this.mode == Mode.CAMPFIRE;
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
        if (current == CampSchedule.EVENING) {
            if (this.npc instanceof BaseGuardianEntity guard && guard.isLeavingTower()) {
                return false;
            }
            long day = Math.floorDiv(level.getDayTime(), CampSchedule.DAY_LENGTH);
            if (this.modeDay != day) {
                this.modeDay = day;
                this.mode = chooseMode();
                this.firePos = null;
                this.seat = null;
                if (this.mode == Mode.CAMPFIRE) {
                    this.seat = fireSeat(level, camp);
                    if (this.seat == null) {
                        // Если вокруг костра нет свободной клетки, безопасный
                        // резерв — палатка. Сам режим не зацикливает поиск.
                        this.mode = Mode.TENT;
                    }
                }
            }
            if (this.mode == Mode.WANDER) {
                // Место отдыха не занимает движение: прогулку выполняет
                // CampWanderGoal, но только в выбранный вечер.
                this.phase = current;
                return false;
            }
        }
        if (current == CampSchedule.NIGHT) {
            this.mode = Mode.TENT;
            this.modeDay = Long.MIN_VALUE;
            this.firePos = null;
            this.seat = null;
        }
        BlockPos restSpot = restSpot(level, camp);
        if (restSpot == null) {
            return false;
        }
        this.phase = current;
        this.spot = this.mode == Mode.CAMPFIRE && this.seat != null ? this.seat : restSpot;
        return true;
    }
    @Override
    public void start() {
        this.arrived = false;
        this.repathTicks = 0;
        this.walkingTicks = 0;
        this.stallTicks = 0;
        this.weaponHolsteredByThisGoal = this.eveningOnly;
        if (this.weaponHolsteredByThisGoal) {
            // Переносом арбалета занимается синхронизация экипировки стража.
            this.npc.setWeaponHolstered(true);
        }
        if (!this.eveningOnly && this.mode == Mode.TENT
                && this.npc.level() instanceof ServerLevel level) {
            long wakeDay = Math.floorDiv(level.getDayTime(), CampSchedule.DAY_LENGTH) + 1L;
            this.wakeDelayTicks = wakeDelayFor(this.npc.getIdentityId(), wakeDay);
        } else {
            this.wakeDelayTicks = 0;
        }
        this.bestDistance = Double.POSITIVE_INFINITY;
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
        if (camp(level) == null) {
            return false;
        }
        CampSchedule current = CampSchedule.of(level);
        if (this.phase == CampSchedule.EVENING && !this.eveningOnly
                && this.npc.getPose() == Pose.SLEEPING && current == CampSchedule.NIGHT) {
            // Уснувшего вечером жителя не будим на границе фаз: он просыпался
            // ровно на 13000 и до утра стоял во дворе. Переводим гол на ночную
            // фазу — дальше его удерживает ветка удержания сна после рассвета.
            this.phase = CampSchedule.NIGHT;
            return true;
        }
        if (this.phase == CampSchedule.NIGHT && !this.eveningOnly
                && this.npc.getPose() == Pose.SLEEPING && current == CampSchedule.DAY) {
            // После рассвета продолжаем удерживать сон до персонального времени
            // пробуждения. При /time set 0 задержка также корректно сохраняется.
            long timeOfDay = Math.floorMod(level.getDayTime(), CampSchedule.DAY_LENGTH);
            return timeOfDay < this.wakeDelayTicks;
        }
        return current == this.phase;
    }

    @Override
    public void tick() {
        this.walkingTicks++;
        double distanceSqr = this.npc.position().distanceToSqr(
                this.spot.getX() + 0.5D, this.spot.getY(), this.spot.getZ() + 0.5D);
        // Толчки соседей или хождение кругами не приближают ко входу.
        if (distanceSqr < this.bestDistance - 0.01D) {
            this.bestDistance = distanceSqr;
            this.stallTicks = 0;
        } else {
            this.stallTicks++;
        }
        if (this.arrived || distanceSqr <= ARRIVE_SQR) {
            this.arrived = true;
            restAction();
            return;
        }
        if (this.stallTicks > GATHER_TIMEOUT) {
            // Путь упёрся (бочка, забор, занятая клетка): отдыхаем там, где
            // стоим, но не кружим по лагерю всю ночь.
            this.arrived = true;
            restAction();
            return;
        }
        if (this.npc.getNavigation().isDone() && this.walkingTicks > REPATH_TICKS
                && this.npc.position().distanceToSqr(this.spot.getX() + 0.5D, this.spot.getY(),
                        this.spot.getZ() + 0.5D) <= 16.0D) {
            // Место занято или путь упёрся: уже стоим в кругу отдыхающих —
            // ложимся рядом, а не ждём у моря погоды.
            this.arrived = true;
            restAction();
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
        // Goal не должен снимать визуальное состояние, установленное другой
        // целью отдыха (например, вечерней прогулкой стража).
        if (this.weaponHolsteredByThisGoal) {
            this.npc.setWeaponHolstered(false);
            this.weaponHolsteredByThisGoal = false;
        }
        this.npc.setWeaponRaised(false);
        NpcLookHelper.releaseGaze(this.npc);
        if (this.seated) {
            this.seated = false;
            this.npc.setPose(Pose.STANDING);
        }
        if (this.npc.getPose() == Pose.SLEEPING) {
            // Тело спало в палатке, а просыпается перед ней: якорь палатки —
            // сплошная коллизия, оставленный в нём житель стоял бы в полотне и
            // не выходил наружу.
            standAtEntrance();
            this.npc.setPose(Pose.STANDING);
        }
        this.npc.noPhysics = false;
        this.npc.setNoGravity(false);
        this.npc.setSleepFacing(null);
    }

    /** Ставит тело на клетку входа своей палатки (снаружи полотна). */
    private void standAtEntrance() {
        BlockPos bed = this.tent;
        if (bed == null || !(this.npc.level() instanceof ServerLevel level)) {
            return;
        }
        BlockPos entrance = CampTents.entrance(level, bed);
        if (entrance != null) {
            this.npc.setPos(entrance.getX() + 0.5D, entrance.getY(),
                    entrance.getZ() + 0.5D);
        }
    }

    /** Место отдыха этого жителя (для отладки и тестов). */
    @Nullable
    public BlockPos getSpot() {
        return this.spot;
    }

    /** Спит ли житель уже сейчас (для отладки и тестов). */
    public boolean isSleeping() {
        return this.arrived && this.npc.getPose() == Pose.SLEEPING;
    }

    /** Индивидуальная задержка пробуждения после рассвета (0–300 тиков). */
    public int getWakeDelayTicks() {
        return this.wakeDelayTicks;
    }

    /** Выбранное занятие у костра или обычный отдых. */
    private void restAction() {
        if (this.mode == Mode.CAMPFIRE) {
            sitByFire();
        } else {
            rest();
        }
    }

    /** Сесть рядом с костром и удерживать взгляд на огне. */
    private void sitByFire() {
        this.npc.getNavigation().stop();
        this.npc.noPhysics = false;
        this.npc.setNoGravity(false);
        if (this.npc.getPose() == Pose.SLEEPING) {
            this.npc.setPose(Pose.STANDING);
        }
        this.npc.setSleepFacing(null);
        this.npc.setPose(Pose.SITTING);
        this.seated = true;
        this.npc.setDeltaMovement(0.0D, 0.0D, 0.0D);
        if (this.firePos != null) {
            double dx = this.firePos.getX() + 0.5D - this.npc.getX();
            double dz = this.firePos.getZ() + 0.5D - this.npc.getZ();
            if (dx * dx + dz * dz > 1.0E-4D) {
                float yaw = (float) (Math.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
                this.npc.setYRot(yaw);
                this.npc.yBodyRot = yaw;
                this.npc.yBodyRotO = yaw;
            }
            // While seated, a nearby visible player takes precedence over
            // the fire. aimGaze is updated every tick and interpolated by the
            // entity, so the head turns independently without rotating the torso.
            Player lookTarget = null;
            double nearestPlayerSqr = 6.0D * 6.0D;
            for (Player player : this.npc.level().getEntitiesOfClass(
                    Player.class, this.npc.getBoundingBox().inflate(6.0D, 3.0D, 6.0D),
                    candidate -> candidate.isAlive() && !candidate.isSpectator()
                            && this.npc.hasLineOfSight(candidate))) {
                double distanceSqr = this.npc.distanceToSqr(player);
                if (distanceSqr < nearestPlayerSqr) {
                    nearestPlayerSqr = distanceSqr;
                    lookTarget = player;
                }
            }
            if (lookTarget != null) {
                Vec3 eyes = lookTarget.getEyePosition();
                NpcLookHelper.lookAt(this.npc, eyes.x, eyes.y, eyes.z);
            } else {
                NpcLookHelper.lookAt(this.npc,
                        this.firePos.getX() + 0.5D, this.firePos.getY() + 1.0D,
                        this.firePos.getZ() + 0.5D);
            }
        }
    }

    private void rest() {
        this.npc.getNavigation().stop();
        if (this.arrived && (this.phase == CampSchedule.NIGHT && !this.eveningOnly
                || this.phase == CampSchedule.EVENING && this.mode == Mode.TENT)) {
            // Тело ложится в палатке, даже если дошёл только до входа. Страж
            // вечером тоже может поспать — до ночной смены он успевает встать.
            BlockPos bed = this.tent != null ? this.tent : this.spot;
            BlockState state = this.npc.level().getBlockState(bed);
            boolean inTent = state.getBlock() instanceof TentBlock;
            Direction facing = inTent ? state.getValue(TentBlock.FACING) : Direction.NORTH;
            // Голова к задней стенке палатки, ноги к входу: тело вдоль оси палатки.
            Direction sleepFacing = inTent ? facing.getOpposite() : null;
            // Тело ложится по центру палатки: 8 px в сторону задней стенки,
            // иначе голова и плечи выходят за вход.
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

    /**
     * Детерминированная задержка для личности и предстоящих суток.
     * Стабильна при перезагрузке мира и не требует сохранения отдельного таймера.
     */
    private static int wakeDelayFor(UUID identityId, long day) {
        long seed = identityId.getMostSignificantBits()
                ^ Long.rotateLeft(identityId.getLeastSignificantBits(), 17)
                ^ (day * 0x9E3779B97F4A7C15L);
        seed = (seed ^ (seed >>> 30)) * 0xBF58476D1CE4E5B9L;
        seed = (seed ^ (seed >>> 27)) * 0x94D049BB133111EBL;
        seed ^= seed >>> 31;
        return (int) Math.floorMod(seed, (long) WAKE_DELAY_MAX_TICKS + 1L);
    }

    /** Случайное занятие на вечер; только для стража. */
    private Mode chooseMode() {
        if (this.forcedMode != null) {
            return this.forcedMode;
        }
        return modeFor(this.npc.getIdentityId(), this.modeDay);
    }

    /**
     * Детерминированное вечернее занятие без зависимости от порядка вызова
     * Goal.canUse(). Другие цели могут узнать режим до запуска отдыха.
     */
    public static Mode modeFor(UUID identityId, long day) {
        long identity = identityId.getLeastSignificantBits();
        int choice = Math.floorMod(Long.hashCode(identity ^ (day * 0x9E3779B97F4A7C15L)), 3);
        return switch (choice) {
            case 0 -> Mode.CAMPFIRE;
            case 1 -> Mode.WANDER;
            default -> Mode.TENT;
        };
    }

    /** Режим конкретного вечера; не возвращает устаревший выбор прошлых суток. */
    public Mode modeForDay(long day) {
        if (this.forcedMode != null) {
            return this.forcedMode;
        }
        return this.modeDay == day && this.mode != null
                ? this.mode : modeFor(this.npc.getIdentityId(), day);
    }

    /**
     * Ближайшее свободное место рядом с костром лагеря.
     *
     * <p>Костёр не заносится в запись лагеря, поэтому ищем его блок рядом с
     * центром. Садимся только на клетку, где помещается тело и есть опора,
     * и только если там уже не сидит другой житель.
     */
    @Nullable
    private BlockPos fireSeat(ServerLevel level, CampRecord camp) {
        BlockPos center = camp.getCenter();
        BlockPos fire = null;
        int best = Integer.MAX_VALUE;
        for (int dx = -FIRE_SEARCH; dx <= FIRE_SEARCH; dx++) {
            for (int dz = -FIRE_SEARCH; dz <= FIRE_SEARCH; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos pos = center.offset(dx, dy, dz);
                    if (!level.getBlockState(pos).is(Blocks.CAMPFIRE)) {
                        continue;
                    }
                    int distance = (int) Math.min(Integer.MAX_VALUE,
                            pos.distSqr(this.npc.blockPosition()));
                    if (distance < best) {
                        best = distance;
                        fire = pos;
                    }
                }
            }
        }
        if (fire == null) {
            return null;
        }
        this.firePos = fire;
        List<BlockPos> seats = new ArrayList<>();
        // Площадка костра — 3×3: проверяем все восемь клеток по периметру,
        // а не только четыре стороны света. На четырёх сторонах могут стоять
        // декорации или проходить дорожка, хотя диагональные клетки свободны.
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                BlockPos around = fire.offset(dx, 0, dz);
                BlockPos standable = standableCell(level, around, camp);
                if (standable == null || occupied(level, standable)) {
                    continue;
                }
                seats.add(standable);
            }
        }
        seats.sort(Comparator.comparingDouble(pos -> pos.distSqr(this.npc.blockPosition())));
        return seats.isEmpty() ? null : seats.get(0);
    }

    /** На клетке уже сидит другой житель. */
    private boolean occupied(ServerLevel level, BlockPos pos) {
        AABB box = new AABB(pos).inflate(0.6D);
        for (BaseSurvivorEntity other : level.getEntitiesOfClass(BaseSurvivorEntity.class, box)) {
            if (other != this.npc && other.getPose() == Pose.SITTING) {
                return true;
            }
        }
        return false;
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
            // Идём ко входу: под полотном сплошная коллизия, шагнуть туда
            // нельзя. Лёг житель уже на месте — rest() кладёт тело в палатку.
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
