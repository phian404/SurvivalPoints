package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.camp.gen.CampStructurePlacer;
import com.phian404.survivalpoints.camp.model.CampPost;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSavedData;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.ai.GuardPostGoal;
import com.phian404.survivalpoints.entity.ai.GuardianMeleeAttackGoal;
import com.phian404.survivalpoints.entity.ai.GuardianRangedAttackGoal;
import com.phian404.survivalpoints.entity.ai.GuardianRetreatGoal;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

/**
 * GameTest-сценарий поста стража.
 *
 * <p>Стража ставят вдали от поста с курсом наружу, который не совпадает ни с
 * направлением подхода, ни с направлением от центра лагеря. Тест проверяет,
 * что страж сам доходит до клетки поста, остаётся в ней и разворачивается
 * наружу — то есть пост из данных лагеря действительно управляет поведением.
 */
@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class GuardPostGameTests {

    /** Сектор осмотра у стены — как в голе (градусы в каждую сторону). */
    private static final float SCAN_AMPLITUDE = 20.0F;

    /** Окно наблюдения за осмотром (тики): половина периода качания. */
    private static final int SAMPLE_TICKS = 70;

    /** Предельный шаг стража за тик при подходе к посту (блоки). */
    private static final double MAX_STEP_PER_TICK = 0.6D;

    /** Предельное время подъёма от входа на вышку до клетки поста (тики). */
    private static final int MAX_TOWER_TICKS = 400;

    /** Ночь расписания: пост стража — вышка. */
    private static final long NIGHT_TIME = 14000L;

    @GameTest(template = "empty3x3x3", timeoutTicks = 600)
    public static void guard_reaches_post_and_faces_out(GameTestHelper helper) {
        platform(helper);
        ServerLevel level = helper.getLevel();

        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos postPos = helper.absolutePos(new BlockPos(4, 1, 2));
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(0, 1, 2));

        // Курс 45° задан постом явно: он не совпадает с направлением подхода
        // (запад) и с направлением от центра лагеря (восток).
        float outwardYaw = 45.0F;
        CampRecord camp = new CampRecord("gametest_guard", center, 8, null);
        CampPost post = new CampPost(CampPost.Type.WALL, postPos, outwardYaw);
        camp.addPost(post);
        camp.assignGuardian(guard.getIdentityId(), post);
        CampSavedData.get(level).addCamp(camp);
        guard.setCampId(camp.getId());
        guard.setCampPostId(post.getId());

        // Вторая фаза: страж в клетке поста и осматривается. Разброс курса за
        // окно наблюдения доказывает, что доворот действительно работает: без
        // него тело смотрит в одну сторону и разброс равен нулю.
        float[] seen = {Float.NaN, Float.NaN};
        int[] samples = {0};
        pollUntil(helper, 300, "страж дошёл до поста",
                () -> pollUntil(helper, 120, "страж осматривается на посту",
                        succeedAndDiscard(helper, guard), () -> {
                    requireInCell(guard, postPos, "на посту");
                    GuardPostGoal goal = postGoal(guard);
                    if (goal == null || !goal.isAtPost()) {
                        throw new IllegalStateException("гол поста не удерживает стража: "
                                + describe(goal, guard));
                    }
                    float body = guard.yBodyRot;
                    float error = Math.abs(Mth.wrapDegrees(body - outwardYaw));
                    if (error > SCAN_AMPLITUDE + 8.0F) {
                        throw new IllegalStateException("страж смотрит не наружу: тело "
                                + body + "°, пост " + outwardYaw + "°, ошибка " + error + "°");
                    }
                    seen[0] = Float.isNaN(seen[0]) ? body : Math.min(seen[0], body);
                    seen[1] = Float.isNaN(seen[1]) ? body : Math.max(seen[1], body);
                    if (++samples[0] < SAMPLE_TICKS) {
                        throw new IllegalStateException("наблюдаем " + samples[0] + "/" + SAMPLE_TICKS);
                    }
                    float swing = seen[1] - seen[0];
                    if (swing < 12.0F) {
                        throw new IllegalStateException("страж не осматривается: разброс курса "
                                + swing + "° за " + SAMPLE_TICKS + " тиков");
                    }
                }),
                () -> requireInCell(guard, postPos, "на подходе"));
    }

    /**
     * Страж идёт на пост шагом, а не рывками.
     *
     * <p>Раньше пост передавал в {@code followPath} скорость {@code 1.0} —
     * это около блока за тик: страж перелетал клетку поста, не мог встать и
     * со стороны двигался рывками. Замеряем фактический шаг за тик.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 400)
    public static void guard_walks_to_post_without_jerks(GameTestHelper helper) {
        platform(helper);
        ServerLevel level = helper.getLevel();

        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos postPos = helper.absolutePos(new BlockPos(4, 1, 2));
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(0, 1, 2));

        CampRecord camp = new CampRecord("gametest_guard_step", center, 8, null);
        CampPost post = new CampPost(CampPost.Type.WALL, postPos, 45.0F);
        camp.addPost(post);
        camp.assignGuardian(guard.getIdentityId(), post);
        CampSavedData.get(level).addCamp(camp);
        guard.setCampId(camp.getId());
        guard.setCampPostId(post.getId());

        double[] last = {guard.getX(), guard.getZ()};
        double[] maxStep = {0.0D};
        pollUntil(helper, 300, "страж дошёл до поста ровным шагом", () -> {
            if (maxStep[0] > MAX_STEP_PER_TICK) {
                throw new IllegalStateException("рывок: " + maxStep[0] + " блока за тик, "
                        + describe(postGoal(guard), guard));
            }
            succeedAndDiscard(helper, guard).run();
        }, () -> {
            double step = Math.hypot(guard.getX() - last[0], guard.getZ() - last[1]);
            if (step > maxStep[0]) {
                maxStep[0] = step;
            }
            last[0] = guard.getX();
            last[1] = guard.getZ();
            requireInCell(guard, postPos, "на подходе");
        });
    }

    /**
     * Враг снимает стража с поста.
     *
     * <p>Пока страж стоит на посту, он держит корпус «наружу» и не двигается.
     * Цель должна вытеснить гол поста, иначе страж так и стоит, глядя в стену,
     * пока его бьют.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 700)
    public static void combat_takes_guard_off_post(GameTestHelper helper) {
        platform(helper);
        ServerLevel level = helper.getLevel();

        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos postPos = helper.absolutePos(new BlockPos(4, 1, 2));
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(0, 1, 2));

        CampRecord camp = new CampRecord("gametest_guard_combat", center, 8, null);
        CampPost post = new CampPost(CampPost.Type.WALL, postPos, 45.0F);
        camp.addPost(post);
        camp.assignGuardian(guard.getIdentityId(), post);
        CampSavedData.get(level).addCamp(camp);
        guard.setCampId(camp.getId());
        guard.setCampPostId(post.getId());

        pollUntil(helper, 300, "страж встал на пост", () -> {
            Mob zombie = (Mob) EntityType.ZOMBIE.create(level);
            if (zombie == null) {
                throw new IllegalStateException("зомби не создан");
            }
            BlockPos zombiePos = helper.absolutePos(new BlockPos(4, 1, 4));
            zombie.moveTo(zombiePos.getX() + 0.5D, zombiePos.getY(), zombiePos.getZ() + 0.5D);
            level.addFreshEntity(zombie);

            pollUntil(helper, 200, "страж сошёл с поста на врага",
                    succeedAndDiscard(helper, zombie), () -> {
                if (guard.getTarget() != zombie) {
                    throw new IllegalStateException("страж не взял цель: "
                            + describe(postGoal(guard), guard));
                }
                GuardPostGoal goal = postGoal(guard);
                if (goal != null && goal.isAtPost()) {
                    throw new IllegalStateException("страж остался на посту при враге: "
                            + describe(goal, guard));
                }
            });
        }, () -> requireInCell(guard, postPos, "на посту"));
    }

    /**
     * Страж поднимает оружие к плечу, пока цель в окне стрельбы, и опускает,
     * когда цель исчезает.
     *
     * <p>Флаг чисто визуальный: он не меняет ни выбор цели, ни стрельбу.
     * Проверяем оба перехода, потому что залипший поднятым флаг означал бы
     * вечную позу прицела у опустившего оружие стража.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 700)
    public static void guard_raises_weapon_at_target(GameTestHelper helper) {
        platform(helper);
        ServerLevel level = helper.getLevel();

        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos postPos = helper.absolutePos(new BlockPos(4, 1, 2));
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(0, 1, 2));

        CampRecord camp = new CampRecord("gametest_guard_aim", center, 8, null);
        CampPost post = new CampPost(CampPost.Type.WALL, postPos, 45.0F);
        camp.addPost(post);
        camp.assignGuardian(guard.getIdentityId(), post);
        CampSavedData.get(level).addCamp(camp);
        guard.setCampId(camp.getId());
        guard.setCampPostId(post.getId());

        Mob zombie = (Mob) EntityType.ZOMBIE.create(level);
        if (zombie == null) {
            throw new IllegalStateException("зомби не создан");
        }
        BlockPos zombiePos = helper.absolutePos(new BlockPos(4, 1, 4));
        zombie.moveTo(zombiePos.getX() + 0.5D, zombiePos.getY(), zombiePos.getZ() + 0.5D);
        level.addFreshEntity(zombie);

        pollUntil(helper, 200, "оружие поднято на цель", () -> {
            zombie.discard();
            pollUntil(helper, 100, "оружие опущено после потери цели",
                    succeedAndDiscard(helper, guard), () -> {
                // Соседние сценарии идут параллельно в том же мире: если страж уже
                // взял чужого монстра, поднятое оружие законно и не о флаге.
                if (guard.isWeaponRaised() && guard.getTarget() == null) {
                    throw new IllegalStateException("оружие осталось поднятым: "
                            + describe(postGoal(guard), guard));
                }
            });
        }, () -> {
            if (guard.getTarget() != zombie && !zombie.isRemoved()) {
                throw new IllegalStateException("страж не взял цель: "
                        + describe(postGoal(guard), guard));
            }
            if (!guard.isWeaponRaised()) {
                throw new IllegalStateException("оружие не поднято при цели в окне: "
                        + describe(postGoal(guard), guard));
            }
        });
    }

    /** Страж стоит ровно в клетке поста. */
    private static void requireInCell(BaseGuardianEntity guard, BlockPos postPos, String stage) {
        if (!guard.blockPosition().equals(postPos)) {
            throw new IllegalStateException(stage + ": страж не в клетке поста: "
                    + guard.blockPosition() + " вместо " + postPos
                    + " " + describe(postGoal(guard), guard));
        }
    }

    /**
     * Страж поднимается на пост по ступени в один блок.
     *
     * <p>Настил вышки выше двора, поэтому пост на вышке достижим только если
     * pathfinder стража берёт подъём на блок. Тест ставит одну ступень и ждёт,
     * что страж стоит в клетке над ней.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 600)
    public static void guard_climbs_one_block_step_to_post(GameTestHelper helper) {
        platform(helper);
        ServerLevel level = helper.getLevel();
        level.setBlock(helper.absolutePos(new BlockPos(1, 1, 2)),
                Blocks.STONE.defaultBlockState(), 3);

        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos postPos = helper.absolutePos(new BlockPos(1, 2, 2));
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(0, 1, 2));

        CampRecord camp = new CampRecord("gametest_guard_step", center, 8, null);
        CampPost post = new CampPost(CampPost.Type.WALL, postPos, 270.0F);
        camp.addPost(post);
        camp.assignGuardian(guard.getIdentityId(), post);
        CampSavedData.get(level).addCamp(camp);
        guard.setCampId(camp.getId());
        guard.setCampPostId(post.getId());

        pollUntil(helper, 300, "страж поднялся на ступень к посту",
                succeedAndDiscard(helper, guard),
                () -> requireInCell(guard, postPos, "на ступени"));
    }

    /**
     * Страж проходит от входа в вышку до клетки, отмеченной структурным блоком.
     *
     * <p>Шаблон {@code survivalpoints:watchtower} ставится в мир как есть, маркер
     * снимается, а пост назначается ровно в его координаты. Тест проверяет не
     * геометрию, а реальный pathfinder моба: подъём по stairs и настилу.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 1200)
    public static void guard_reaches_watchtower_post(GameTestHelper helper) {
        platform(helper);
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(0, 1, 0));
        StructureTemplate template = level.getStructureManager()
                .get(new ResourceLocation("survivalpoints", "watchtower"))
                .orElseThrow(() -> new IllegalStateException("шаблон вышки не читается"));
        StructurePlaceSettings settings = new StructurePlaceSettings().setIgnoreEntities(true);
        template.placeInWorld(level, origin, origin, settings, level.random, 3);

        // Клетка поста берётся из маркера шаблона: при смене модели вышки
        // координаты меняются, и зашитое смещение разошлось бы с шаблоном.
        BlockPos postPos = template.filterBlocks(origin, settings, Blocks.STRUCTURE_BLOCK).stream()
                .filter(info -> info.nbt() != null && CampStructurePlacer.POI_PREFIX.concat("guard_post")
                        .equals(info.nbt().getString("metadata")))
                .map(StructureTemplate.StructureBlockInfo::pos)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("в шаблоне вышки нет маркера поста"));
        level.setBlock(postPos, Blocks.AIR.defaultBlockState(), 3);

        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(2, 1, 0));

        CampRecord camp = new CampRecord("gametest_guard_tower", origin.offset(2, 0, 2), 8, null);
        CampPost post = new CampPost(CampPost.Type.WALL, postPos, 0.0F);
        camp.addPost(post);
        camp.assignGuardian(guard.getIdentityId(), post);
        CampSavedData.get(level).addCamp(camp);
        guard.setCampId(camp.getId());
        guard.setCampPostId(post.getId());

        long start = level.getGameTime();
        pollUntil(helper, 600, "страж поднялся в клетку поста на вышке", () -> {
            long elapsed = level.getGameTime() - start;
            if (elapsed > MAX_TOWER_TICKS) {
                throw new IllegalStateException("дорога от входа до поста заняла " + elapsed
                        + " тиков, предел " + MAX_TOWER_TICKS + ": пауза");
            }
            // На посту страж стоит, а не гуляет вокруг: держим ещё сотню тиков.
            pollUntil(helper, 100, "страж не покидает пост на вышке",
                    succeedAndDiscard(helper, guard),
                    () -> requireInCell(guard, postPos, "на вышке"));
        }, () -> requireInCell(guard, postPos, "на вышке"));
    }

    /**
     * Дежурный на вышке ведёт бой с врагом снизу, не покидая пост.
     *
     * <p>Раньше паника (отступление) перехватывала управление у стрельбы, и
     * страж замирал на настиле, не отвечая врагу. Теперь на вышке отступление
     * уступает дальнему бою: страж остаётся в клетке поста и стреляет.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 700, batch = "guardTowerNight")
    public static void tower_guard_holds_post_and_fires(GameTestHelper helper) {
        platform(helper);
        ServerLevel level = helper.getLevel();
        level.setDayTime(NIGHT_TIME);

        level.setBlock(helper.absolutePos(new BlockPos(2, 1, 2)), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(helper.absolutePos(new BlockPos(2, 2, 2)), Blocks.STONE.defaultBlockState(), 3);

        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos postPos = helper.absolutePos(new BlockPos(2, 3, 2));
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(2, 3, 2));

        CampRecord camp = new CampRecord("gametest_guard_tower_duty", center, 8, null);
        CampPost post = new CampPost(CampPost.Type.TOWER, postPos, 0.0F);
        camp.addPost(post);
        camp.assignGuardian(guard.getIdentityId(), post);
        CampSavedData.get(level).addCamp(camp);
        guard.setCampId(camp.getId());
        guard.setCampPostId(post.getId());

        pollUntil(helper, 100, "страж занял пост вышки", () -> {
            // Паника: мало ХП и живая цель — раньше она и уводила стража с поста.
            guard.setHealth(guard.getMaxHealth() * 0.2F);
            // EntityType.create не зовёт finalizeSpawn, поэтому арбалет
            // (штатное оружие стража) выдаём вручную.
            guard.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.CROSSBOW));

            Mob zombie = (Mob) EntityType.ZOMBIE.create(level);
            if (zombie == null) {
                throw new IllegalStateException("зомби не создан");
            }
            zombie.setNoAi(true);
            BlockPos zombiePos = helper.absolutePos(new BlockPos(4, 1, 3));
            zombie.moveTo(zombiePos.getX() + 0.5D, zombiePos.getY(), zombiePos.getZ() + 0.5D);
            level.addFreshEntity(zombie);
            int shotsBefore = guard.getShotsFired();

            pollUntil(helper, 300, "страж на вышке ведёт бой, не покидая пост", () -> {
                level.setDayTime(1000L);
                // Враг вплотную: дежурный обязан остаться с арбалетом.
                Mob close = (Mob) EntityType.ZOMBIE.create(level);
                if (close == null) {
                    throw new IllegalStateException("ближний зомби не создан");
                }
                close.setNoAi(true);
                BlockPos closePos = helper.absolutePos(new BlockPos(1, 1, 2));
                close.moveTo(closePos.getX() + 0.5D, closePos.getY(), closePos.getZ() + 0.5D);
                level.addFreshEntity(close);
                pollUntil(helper, 80, "враг вплотную не включает меч на вышке",
                        succeedAndDiscard(helper, close, zombie), () -> {
                    if (isRunning(guard, GuardianMeleeAttackGoal.class)) {
                        throw new IllegalStateException("на вышке страж взялся за меч: "
                                + describe(postGoal(guard), guard));
                    }
                    requireInCell(guard, postPos, "на посту");
                });
            }, () -> {
                GuardPostGoal any = anyPostGoal(guard);
                if (guard.getTarget() != zombie) {
                    throw new IllegalStateException("страж не взял цель снизу: "
                            + describe(postGoal(guard), guard));
                }
                if (isRunning(guard, GuardianRetreatGoal.class)) {
                    throw new IllegalStateException("на вышке включилось отступление: "
                            + describe(postGoal(guard), guard));
                }
                if (!isRunning(guard, GuardianRangedAttackGoal.class)) {
                    throw new IllegalStateException("на вышке не работает дальний бой: "
                            + describe(postGoal(guard), guard));
                }
                requireInCell(guard, postPos, "на вышке под огнём");
                if (guard.getShotsFired() <= shotsBefore) {
                    throw new IllegalStateException("страж не стреляет с вышки: duty="
                            + guard.isOnTowerDuty() + " post=" + (any == null ? "нет" : any.getPost())
                            + " hand=" + guard.getMainHandItem() + " charge="
                            + guard.getCrossbowChargeTime() + " los=" + guard.hasLineOfSight(zombie)
                            + " dist=" + guard.distanceTo(zombie) + " "
                            + describe(postGoal(guard), guard));
                }
            });
        }, () -> {
            GuardPostGoal goal = postGoal(guard);
            if (goal == null || !goal.isAtPost()) {
                throw new IllegalStateException("страж не встал на пост вышки: "
                        + describe(goal, guard));
            }
            if (!goal.isOnTowerDuty(level)) {
                throw new IllegalStateException("пост вышки не опознан как дежурство: "
                        + describe(goal, guard));
            }
        });
    }

    /**
     * После боя страж возвращается на пост текущей фазы.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 900)
    public static void guard_returns_to_post_after_combat(GameTestHelper helper) {
        platform(helper);
        ServerLevel level = helper.getLevel();

        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos postPos = helper.absolutePos(new BlockPos(4, 1, 2));
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(0, 1, 2));

        CampRecord camp = new CampRecord("gametest_guard_return", center, 8, null);
        CampPost post = new CampPost(CampPost.Type.WALL, postPos, 90.0F);
        camp.addPost(post);
        camp.assignGuardian(guard.getIdentityId(), post);
        CampSavedData.get(level).addCamp(camp);
        guard.setCampId(camp.getId());
        guard.setCampPostId(post.getId());

        pollUntil(helper, 300, "страж встал на пост", () -> {
            Mob zombie = (Mob) EntityType.ZOMBIE.create(level);
            if (zombie == null) {
                throw new IllegalStateException("зомби не создан");
            }
            zombie.setNoAi(true);
            BlockPos zombiePos = helper.absolutePos(new BlockPos(1, 1, 2));
            zombie.moveTo(zombiePos.getX() + 0.5D, zombiePos.getY(), zombiePos.getZ() + 0.5D);
            level.addFreshEntity(zombie);

            pollUntil(helper, 200, "страж взял цель и сошёл с поста", () -> {
                zombie.discard();
                guard.setTarget(null);
                pollUntil(helper, 400, "страж вернулся на пост после боя",
                        succeedAndDiscard(helper, guard),
                        () -> requireInCell(guard, postPos, "после боя"));
            }, () -> {
                if (guard.getTarget() != zombie) {
                    throw new IllegalStateException("страж не взял цель: "
                            + describe(postGoal(guard), guard));
                }
                if (guard.blockPosition().equals(postPos)) {
                    throw new IllegalStateException("страж остался на посту при враге: "
                            + describe(postGoal(guard), guard));
                }
            });
        }, () -> requireInCell(guard, postPos, "на посту"));
    }

    /**
     * Цель снята, но враг жив: гол дальнего боя обязан остановиться, а страж —
     * вернуться на пост.
     *
     * <p>Раньше гол хранил собственную ссылку на цель и не сверял её с
     * {@code getTarget()}. После сброса цели (убежала из виду или ушла
     * далеко) гол оставался запущенным: каждый тик держал рубеж и обнулял
     * маршрут. Страж замирал, оружие не поднималось, потому что цель сущности
     * уже {@code null}, и выстрелов не было ни по старой цели, ни по новой.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 900)
    public static void guard_leaves_combat_when_target_dropped(GameTestHelper helper) {
        platform(helper);
        ServerLevel level = helper.getLevel();

        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos postPos = helper.absolutePos(new BlockPos(4, 1, 2));
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(0, 1, 2));

        CampRecord camp = new CampRecord("gametest_guard_drop", center, 8, null);
        CampPost post = new CampPost(CampPost.Type.WALL, postPos, 90.0F);
        camp.addPost(post);
        camp.assignGuardian(guard.getIdentityId(), post);
        CampSavedData.get(level).addCamp(camp);
        guard.setCampId(camp.getId());
        guard.setCampPostId(post.getId());

        pollUntil(helper, 300, "страж встал на пост", () -> {
            Mob zombie = (Mob) EntityType.ZOMBIE.create(level);
            if (zombie == null) {
                throw new IllegalStateException("зомби не создан");
            }
            zombie.setNoAi(true);
            BlockPos zombiePos = helper.absolutePos(new BlockPos(1, 1, 2));
            zombie.moveTo(zombiePos.getX() + 0.5D, zombiePos.getY(), zombiePos.getZ() + 0.5D);
            level.addFreshEntity(zombie);

            pollUntil(helper, 200, "страж взял цель и сошёл с поста", () -> {
                // Враг жив, но уходит далеко: BaseGuardianEntity сбрасывает
                // цель, гол не должен остаться со старой ссылкой.
                zombie.moveTo(zombie.getX() + 40.0D, zombie.getY(), zombie.getZ());
                guard.setTarget(null);
                pollUntil(helper, 200, "страж вышел из боя после сброса цели", () ->
                        pollUntil(helper, 400, "страж вернулся на пост после сброса цели",
                                succeedAndDiscard(helper, zombie),
                                () -> requireInCell(guard, postPos, "после сброса цели")),
                        () -> {
                            if (guard.isCombatGoalActive()) {
                                throw new IllegalStateException("страж остался в бою без цели: "
                                        + describe(postGoal(guard), guard));
                            }
                        });
            }, () -> {
                if (guard.getTarget() != zombie) {
                    throw new IllegalStateException("страж не взял цель: "
                            + describe(postGoal(guard), guard));
                }
                if (guard.blockPosition().equals(postPos)) {
                    throw new IllegalStateException("страж остался на посту при враге: "
                            + describe(postGoal(guard), guard));
                }
            });
        }, () -> requireInCell(guard, postPos, "на посту"));
    }

    /**
     * Страж покидает рубеж, с которого не видно цель.
     *
     * <p>Раньше рубеж держался бессрочно: страж вставал в рабочей дистанции,
     * между ним и врагом вырастало укрытие — и он замирал на месте с опущенным
     * оружием (стрелять нечем, цели не видно) навсегда. Теперь, простояв слепым
     * {@code STANDOFF_BLIND_TICKS}, он сдаёт рубеж, выходит из-за укрытия и
     * снова получает линию огня.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 900)
    public static void guard_leaves_blind_standoff_position(GameTestHelper helper) {
        platform(helper);
        ServerLevel level = helper.getLevel();

        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos postPos = helper.absolutePos(new BlockPos(4, 1, 2));
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(0, 1, 4));

        CampRecord camp = new CampRecord("gametest_guard_blind", center, 8, null);
        CampPost post = new CampPost(CampPost.Type.WALL, postPos, 45.0F);
        camp.addPost(post);
        camp.assignGuardian(guard.getIdentityId(), post);
        CampSavedData.get(level).addCamp(camp);
        guard.setCampId(camp.getId());
        guard.setCampPostId(post.getId());

        Mob zombie = (Mob) EntityType.ZOMBIE.create(level);
        if (zombie == null) {
            throw new IllegalStateException("зомби не создан");
        }
        zombie.setNoAi(true);
        // Шлем — чтобы зомби не горел на солнце, пока стоит за укрытием.
        zombie.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        BlockPos zombiePos = helper.absolutePos(new BlockPos(0, 1, 0));
        zombie.moveTo(zombiePos.getX() + 0.5D, zombiePos.getY(), zombiePos.getZ() + 0.5D);
        level.addFreshEntity(zombie);

        pollUntil(helper, 400, "страж взял зомби целью", () -> {
            // Укрытие ставим в клетку на линии «страж — зомби»: на общей сцене
            // заранее выбранная клетка легко оказывается мимо линии огня.
            Vec3 from = guard.position();
            BlockPos cover = BlockPos.containing(
                    (from.x + zombie.getX()) / 2.0D,
                    from.y,
                    (from.z + zombie.getZ()) / 2.0D);
            for (int y = 0; y <= 2; y++) {
                level.setBlock(cover.above(y), Blocks.STONE.defaultBlockState(), 3);
            }

            pollUntil(helper, 300, "страж перестал держать слепой рубеж",
                    succeedAndDiscard(helper, zombie), () -> {
                        // Держать слепой рубеж = стоять на месте, всё ещё имея
                        // цель и не видя её. Цель без обзора сбрасывается через
                        // NO_LINE_OF_SIGHT_TICKS; если же страж сдвинулся или
                        // вернул линию огня, удержание уже закончилось.
                        boolean blindHold = guard.getTarget() == zombie
                                && !guard.hasLineOfSight(zombie)
                                && guard.position().distanceToSqr(from) < 1.0D;
                        if (blindHold) {
                            throw new IllegalStateException("страж стоит на слепом рубеже: "
                                    + describe(postGoal(guard), guard));
                        }
                    });
        }, () -> {
            if (guard.getTarget() != zombie) {
                throw new IllegalStateException("страж не взял цель: "
                        + describe(postGoal(guard), guard));
            }
        });
    }

    /**
     * Смена фазы во время боя: страж занимает пост новой фазы, а не старый.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 900, batch = "guardTowerNight")
    public static void guard_takes_new_post_after_phase_change_during_combat(GameTestHelper helper) {
        platform(helper);
        ServerLevel level = helper.getLevel();

        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos dayPos = helper.absolutePos(new BlockPos(1, 1, 2));
        BlockPos nightPos = helper.absolutePos(new BlockPos(3, 1, 2));
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(0, 1, 1));

        CampRecord camp = new CampRecord("gametest_guard_phase", center, 8, null);
        CampPost dayPost = new CampPost(CampPost.Type.WALL, dayPos, 90.0F);
        CampPost nightPost = new CampPost(CampPost.Type.TOWER, nightPos, 90.0F);
        camp.addPost(dayPost);
        camp.addPost(nightPost);
        camp.assignGuardian(guard.getIdentityId(), dayPost);
        CampSavedData.get(level).addCamp(camp);
        guard.setCampId(camp.getId());
        guard.setCampPostId(dayPost.getId());

        pollUntil(helper, 300, "страж встал на дневной пост", () -> {
            Mob zombie = (Mob) EntityType.ZOMBIE.create(level);
            if (zombie == null) {
                throw new IllegalStateException("зомби не создан");
            }
            zombie.setNoAi(true);
            BlockPos zombiePos = helper.absolutePos(new BlockPos(1, 1, 4));
            zombie.moveTo(zombiePos.getX() + 0.5D, zombiePos.getY(), zombiePos.getZ() + 0.5D);
            level.addFreshEntity(zombie);

            pollUntil(helper, 200, "страж взял цель", () -> {
                // Фаза меняется, пока страж сражается: после боя он должен
                // взять пост ночной фазы, а не вернуться на дневной.
                level.setDayTime(NIGHT_TIME);
                zombie.discard();
                guard.setTarget(null);
                pollUntil(helper, 400, "страж занял пост ночной фазы", () -> {
                    level.setDayTime(1000L);
                    succeedAndDiscard(helper, guard).run();
                }, () -> {
                    requireInCell(guard, nightPos, "на ночном посту");
                    GuardPostGoal goal = postGoal(guard);
                    if (goal == null || goal.getPost() == null
                            || goal.getPost().getType() != CampPost.Type.TOWER) {
                        throw new IllegalStateException("пост ночной фазы не вышка: "
                                + describe(goal, guard));
                    }
                });
            }, () -> {
                if (guard.getTarget() != zombie) {
                    throw new IllegalStateException("страж не взял цель: "
                            + describe(postGoal(guard), guard));
                }
            });
        }, () -> requireInCell(guard, dayPos, "на дневном посту"));
    }

    /**
     * Шаблон вышки читается игрой и не повреждён правкой настила.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100)
    public static void watchtower_template_is_readable(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var template = level.getStructureManager()
                .get(new ResourceLocation("survivalpoints", "watchtower")).orElse(null);
        if (template == null) {
            throw new IllegalStateException("шаблон survivalpoints:watchtower не читается");
        }
        var size = template.getSize();
        if (size.getX() != 5 || size.getY() != 8 || size.getZ() != 5) {
            throw new IllegalStateException("неожиданный размер шаблона вышки: "
                    + size.getX() + "x" + size.getY() + "x" + size.getZ());
        }
        helper.succeed();
    }

    /**
     * Правый клик снаряжением по стражу: предмет уходит в его инвентарь.
     *
     * <p>Проверяем на арбалете — ванильном аналоге оружия. Оружие TACZ в
     * GameTest не резолвится: клиентские моды вырезаны из прогона.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100)
    public static void guard_takes_weapon_from_player_hand(GameTestHelper helper) {
        platform(helper);
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(2, 1, 2));
        Player player = helper.makeMockPlayer();
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CROSSBOW));

        guard.interact(player, InteractionHand.MAIN_HAND);

        if (!guard.hasItem(new ItemStack(Items.CROSSBOW))) {
            throw new IllegalStateException("арбалет не попал в инвентарь стража");
        }
        if (!player.getAbilities().instabuild && !player.getMainHandItem().isEmpty()) {
            throw new IllegalStateException("арбалет остался в руке игрока: " + player.getMainHandItem());
        }
        succeedAndDiscard(helper, guard).run();
    }

    /**
     * Страж подбирает патроны с земли, но не любой мусор.
     *
     * <p>Подбор вызывает {@code Mob.aiStep}, поэтому предмет должен лежать в
     * хитбоксе — кладём его прямо под ноги стражу. Рядом оставляем камень:
     * он не снаряжение и обязан остаться на земле.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 200)
    public static void guard_picks_up_ammo_from_ground(GameTestHelper helper) {
        platform(helper);
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(2, 1, 2));
        ServerLevel level = helper.getLevel();

        ItemEntity ammo = new ItemEntity(level, guard.getX() + 0.3D, guard.getY(), guard.getZ() + 0.3D,
                new ItemStack(Items.ARROW, 5));
        ammo.setPickUpDelay(0);
        level.addFreshEntity(ammo);

        ItemEntity junk = new ItemEntity(level, guard.getX() - 0.3D, guard.getY(), guard.getZ() - 0.3D,
                new ItemStack(Items.COBBLESTONE, 5));
        junk.setPickUpDelay(0);
        level.addFreshEntity(junk);

        pollUntil(helper, 60, "страж подобрал стрелы", succeedAndDiscard(helper, guard), () -> {
            if (ammo.isAlive()) {
                throw new IllegalStateException("стрелы лежат на земле");
            }
            if (!guard.hasItem(new ItemStack(Items.ARROW))) {
                throw new IllegalStateException("стрел нет в инвентаре стража");
            }
            if (guard.hasItem(new ItemStack(Items.COBBLESTONE))) {
                throw new IllegalStateException("камень попал в инвентарь — это не снаряжение");
            }
        });
    }

    @Nullable
    private static GuardPostGoal postGoal(BaseGuardianEntity guard) {
        for (WrappedGoal wrapped : guard.goalSelector.getRunningGoals().toList()) {
            if (wrapped.getGoal() instanceof GuardPostGoal goal) {
                return goal;
            }
        }
        return null;
    }

    /** Гол поста независимо от того, запущен он сейчас или уступил бою. */
    @Nullable
    private static GuardPostGoal anyPostGoal(BaseGuardianEntity guard) {
        for (WrappedGoal wrapped : guard.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof GuardPostGoal goal) {
                return goal;
            }
        }
        return null;
    }

    private static boolean isRunning(BaseGuardianEntity guard, Class<? extends Goal> type) {
        return guard.goalSelector.getRunningGoals()
                .anyMatch(wrapped -> type.isInstance(wrapped.getGoal()));
    }

    private static String describe(@Nullable GuardPostGoal goal, BaseGuardianEntity guard) {
        return "[goal=" + (goal == null ? "нет" : "пост yaw=" + (int) goal.getOutwardYaw())
                + " onPost=" + (goal != null && goal.isAtPost())
                + " pos=" + guard.blockPosition()
                + " body=" + (int) guard.yBodyRot
                + " target=" + guard.getTarget()
                + " рядом=" + nearbyMobs(guard) + "]";
    }

    /** Мобы вокруг стража: чужие сущности в сцене объясняют неверную цель. */
    private static String nearbyMobs(BaseGuardianEntity guard) {
        List<String> found = new ArrayList<>();
        for (Mob mob : guard.level().getEntitiesOfClass(Mob.class,
                guard.getBoundingBox().inflate(16.0D), mob -> mob != guard)) {
            found.add(EntityType.getKey(mob.getType()).getPath()
                    + "@" + mob.blockPosition() + (mob.isRemoved() ? "(removed)" : ""));
        }
        return found.isEmpty() ? "пусто" : String.join(", ", found);
    }

    private static void platform(GameTestHelper helper) {
        // Сценарии идут по одному в общей области, но страж и предметы прошлого
        // сценария её переживают: оставшийся в клетке поста страж физически не
        // пускает следующего. Чистим площадку до раскладки камня.
        clearScene(helper);
        // Пост занимается по расписанию: днём — свой, ночью — вышка. Сценарии
        // расписания перематывают сутки в общем мире, поэтому день выставляем сами.
        helper.getLevel().setDayTime(1000L);
        for (int x = 0; x <= 4; x++) {
            for (int z = 0; z <= 4; z++) {
                helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, 0, z)),
                        Blocks.STONE.defaultBlockState(), 3);
            }
        }
    }

    /**
     * Завершить сценарий и убрать созданных им мобов.
     *
     * <p>Мобов спавним напрямую в мир, поэтому GameTest их не убирает сам:
     * оставленный зомби уходит гулять и следующий сценарий ловит его как цель,
     * стражи сходят с постов, а проверки падают.
     */
    private static Runnable succeedAndDiscard(GameTestHelper helper, Entity... leftovers) {
        return () -> {
            for (Entity entity : leftovers) {
                if (entity != null) {
                    entity.discard();
                }
            }
            helper.succeed();
        };
    }

    /**
     * Младенец-зомби вплотную к стражу не загоняет его в вечный отход.
     *
     * <p>Младенец идёт быстрее стража, поэтому «пятиться, пока не оторвусь»
     * для него невыполнимо: дистанция не растёт, и без правила «нет прироста —
     * держу рубеж» страж пятился бы бесконечно и не стрелял (так и было в игре).
     * Проверяем обратное: за отведённое время страж либо стреляет, либо бьёт
     * мечом — то есть наносит урон, а не просто топчется спиной вперёд.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 700)
    public static void baby_zombie_chase_does_not_stall_guard(GameTestHelper helper) {
        platform(helper);
        ServerLevel level = helper.getLevel();

        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos postPos = helper.absolutePos(new BlockPos(4, 1, 2));
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(0, 1, 2));

        CampRecord camp = new CampRecord("gametest_guard_baby", center, 8, null);
        CampPost post = new CampPost(CampPost.Type.WALL, postPos, 45.0F);
        camp.addPost(post);
        camp.assignGuardian(guard.getIdentityId(), post);
        CampSavedData.get(level).addCamp(camp);
        guard.setCampId(camp.getId());
        guard.setCampPostId(post.getId());

        pollUntil(helper, 300, "страж встал на пост", () -> {
            Mob baby = (Mob) EntityType.ZOMBIE.create(level);
            if (baby == null) {
                throw new IllegalStateException("младенец-зомби не создан");
            }
            baby.setBaby(true);
            // Вплотную: меньше блока от стража, отход начинается сразу.
            BlockPos babyPos = postPos.offset(1, 0, 0);
            baby.moveTo(babyPos.getX() + 0.5D, babyPos.getY(), babyPos.getZ() + 0.5D);
            level.addFreshEntity(baby);

            pollUntil(helper, 100, "младенец взял стража целью", () -> {
                pollUntil(helper, 200, "страж не пятится бесконечно: он стреляет или бьёт",
                        succeedAndDiscard(helper, guard, baby), () -> {
                    boolean damaged = baby.isRemoved()
                            || baby.getHealth() < baby.getMaxHealth()
                            || guard.getShotsFired() > 0;
                    if (!damaged) {
                        throw new IllegalStateException("страж пятится и не наносит урона: "
                                + describe(postGoal(guard), guard));
                    }
                });
            }, () -> {
                if (guard.getTarget() != baby && !baby.isRemoved()) {
                    throw new IllegalStateException("страж не взял младенца целью: "
                            + describe(postGoal(guard), guard));
                }
            });
        }, () -> requireInCell(guard, postPos, "на посту"));
    }

    /**
     * Страж, упёршийся в стену, всё равно ведёт огонь.
     *
     * <p>Отходить некуда: за спиной камень, младенец-зомби вплотную. Раньше
     * ветка «отойди перед прицелом» не спрашивала, признан ли отход безнадёжным,
     * и страж каждые 40 тиков заново пытался пятиться, весь бой простояв с
     * опущенным оружием, пока его били. Проверяем: урон по врагу всё равно идёт.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 700)
    public static void guard_pinned_against_wall_still_deals_damage(GameTestHelper helper) {
        platform(helper);
        ServerLevel level = helper.getLevel();

        BlockPos guardPos = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos center = guardPos;
        BaseGuardianEntity guard = spawnGuardian(helper, new BlockPos(2, 1, 2));

        CampRecord camp = new CampRecord("gametest_guard_wall", center, 8, null);
        CampPost post = new CampPost(CampPost.Type.WALL, guardPos, 180.0F);
        camp.addPost(post);
        camp.assignGuardian(guard.getIdentityId(), post);
        CampSavedData.get(level).addCamp(camp);
        guard.setCampId(camp.getId());
        guard.setCampPostId(post.getId());

        // Стена за спиной: пятящийся страж упирается в камень и не двигается.
        for (int x = 1; x <= 3; x++) {
            level.setBlock(helper.absolutePos(new BlockPos(x, 1, 1)),
                    Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(helper.absolutePos(new BlockPos(x, 2, 1)),
                    Blocks.STONE.defaultBlockState(), 3);
        }

        Mob baby = (Mob) EntityType.ZOMBIE.create(level);
        if (baby == null) {
            throw new IllegalStateException("младенец-зомби не создан");
        }
        baby.setBaby(true);
        BlockPos babyPos = helper.absolutePos(new BlockPos(2, 1, 3));
        baby.moveTo(babyPos.getX() + 0.5D, babyPos.getY(), babyPos.getZ() + 0.5D);
        level.addFreshEntity(baby);

        pollUntil(helper, 100, "младенец взял стража целью", () -> {
            pollUntil(helper, 250, "страж у стены стреляет или бьёт, а не терпит",
                    succeedAndDiscard(helper, guard, baby), () -> {
                boolean damaged = baby.isRemoved()
                        || baby.getHealth() < baby.getMaxHealth()
                        || guard.getShotsFired() > 0;
                if (!damaged) {
                    throw new IllegalStateException("страж у стены не наносит урона: "
                            + describe(postGoal(guard), guard));
                }
            });
        }, () -> {
            if (guard.getTarget() != baby && !baby.isRemoved()) {
                throw new IllegalStateException("страж не взял младенца целью: "
                        + describe(postGoal(guard), guard));
            }
        });
    }

    /**
     * Убирает с площадки мобов и предметы прошлого сценария.
     *
     * <p>Стражей и зомби спавним напрямую в мир, поэтому GameTest их не убирает
     * сам, а геометрия у всех сценариев файла одна и та же. Оставшийся в клетке
     * поста страж физически не пускает следующего.
     */
    private static void clearScene(GameTestHelper helper) {
        BlockPos from = helper.absolutePos(new BlockPos(-1, -2, -1));
        BlockPos to = helper.absolutePos(new BlockPos(5, 4, 5)).offset(1, 1, 1);
        AABB area = new AABB(from, to);
        // Строго своя площадка: сценарии файла идут параллельно в общем мире и
        // стоят вплотную, поэтому стирать «с запасом» нельзя — снесёт соседа.
        for (Entity leftover : helper.getLevel().getEntitiesOfClass(Entity.class, area,
                entity -> entity instanceof Mob || entity instanceof ItemEntity)) {
            leftover.discard();
        }
    }

    private static BaseGuardianEntity spawnGuardian(GameTestHelper helper, BlockPos localPos) {
        BaseGuardianEntity guard = EntityType.byString("survivalpoints:base_guardian")
                .map(type -> (BaseGuardianEntity) type.create(helper.getLevel()))
                .orElseThrow(() -> new IllegalStateException("base_guardian не зарегистрирован"));
        BlockPos pos = helper.absolutePos(localPos);
        guard.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
        helper.getLevel().addFreshEntity(guard);
        return guard;
    }

    /**
     * Повторяет условие раз в тик, пока оно не выполнится, и падает с последней
     * причиной, если бюджет тиков исчерпан.
     */
    private static void pollUntil(GameTestHelper helper, int leftTicks, String what,
                                  Runnable onSuccess, Runnable assertion) {
        String problem;
        try {
            assertion.run();
            problem = null;
        } catch (RuntimeException e) {
            problem = String.valueOf(e.getMessage());
        }
        if (problem == null) {
            onSuccess.run();
            return;
        }
        if (leftTicks <= 0) {
            helper.fail(what + ": не выполнено за отведённые тики, последнее: " + problem);
            return;
        }
        helper.runAfterDelay(1, () -> pollUntil(helper, leftTicks - 1, what, onSuccess, assertion));
    }
}
