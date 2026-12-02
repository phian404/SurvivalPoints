package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.config.GuardianTuning;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.GuardianDiagnostics;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * GameTest-сценарии диагностики стража.
 *
 * <p>Диагностика вынесена из сущности в {@link GuardianDiagnostics} отдельным
 * классом. Поведения в игре у неё нет, но на её счётчики опираются боевые
 * проверки и отчеты, поэтому важно, что после выноса они считают то же самое.
 * Отдельного юнит-тестового прогона в проекте нет — проверяем через GameTest.
 */
@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class GuardianDiagnosticsGameTests {

    /**
     * Счётчики боя: выстрелы, попадания стрел и урон считаются раздельно,
     * махи и попадания мечом — тоже.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100)
    public static void diagnostics_count_combat_actions(GameTestHelper helper) {
        platform(helper);
        BaseGuardianEntity guard = spawnGuardian(helper);

        GuardianDiagnostics diagnostics = guard.diagnostics();
        diagnostics.countShot();
        diagnostics.countShot();
        diagnostics.countArrowHit(guard, 4.5F);
        diagnostics.countArrowHit(guard, 2.0F);

        if (diagnostics.getShotsFired() != 2) {
            helper.fail("выстрелов " + diagnostics.getShotsFired() + ", ожидалось 2");
            return;
        }
        if (diagnostics.getArrowsHit() != 2) {
            helper.fail("попаданий " + diagnostics.getArrowsHit() + ", ожидалось 2");
            return;
        }
        if (Math.abs(diagnostics.getDamageDealt() - 6.5F) > 0.01F) {
            helper.fail("урон " + diagnostics.getDamageDealt() + ", ожидалось 6.5");
            return;
        }

        diagnostics.countSwing();
        diagnostics.countSwing();
        diagnostics.countHit();
        String counters = diagnostics.describeAttackCounters();
        if (!"swings=2 hits=1".equals(counters)) {
            helper.fail("счётчики боя: " + counters);
            return;
        }
        succeedAndDiscard(helper, guard).run();
    }

    /**
     * След движения: пустой след — прочерк, накопленный читается по порядку от
     * старого к свежему и не превышает длину кольца.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100)
    public static void diagnostics_motion_trail_keeps_order_and_cap(GameTestHelper helper) {
        platform(helper);
        BaseGuardianEntity guard = spawnGuardian(helper);
        GuardianDiagnostics diagnostics = guard.diagnostics();

        if (diagnostics.hasMotionTrail() || !"-".equals(diagnostics.describeMotionTrail())) {
            helper.fail("пустой след не прочерк: " + diagnostics.describeMotionTrail());
            return;
        }

        diagnostics.pushMotionTrail(true, 1.0D, 0.0D, 0.0F, 0.0F, false, 0, 0, false);
        diagnostics.pushMotionTrail(false, 1.5D, 0.2D, 1.0F, 0.0F, true, 0, 3, true);
        String trail = diagnostics.describeMotionTrail();
        if (trail.indexOf("1.00") < 0 || trail.indexOf("1.50") < 0) {
            helper.fail("след без обоих снимков: " + trail);
            return;
        }
        if (trail.indexOf("1.00") > trail.indexOf("1.50")) {
            helper.fail("след не в порядке от старого к свежему: " + trail);
            return;
        }
        if (trail.indexOf("G/-/") < 0 || trail.indexOf("a/J/") < 0) {
            helper.fail("не отмечены земля и прыжок: " + trail);
            return;
        }

        // Кольцо переполнено: строка не длиннее MOTION_TRAIL_TICKS снимков.
        for (int i = 0; i < GuardianTuning.MOTION_TRAIL_TICKS + 5; i++) {
            diagnostics.pushMotionTrail(true, 2.0D + i, 0.0D, 0.0F, 0.0F, false, 0, 0, false);
        }
        String full = diagnostics.describeMotionTrail();
        int entries = full.split(" ; ", -1).length;
        if (entries != GuardianTuning.MOTION_TRAIL_TICKS) {
            helper.fail("снимков в следе " + entries + ", ожидалось "
                    + GuardianTuning.MOTION_TRAIL_TICKS);
            return;
        }

        diagnostics.clearMotionTrail();
        if (diagnostics.hasMotionTrail() || !"-".equals(diagnostics.describeMotionTrail())) {
            helper.fail("след не очистился: " + diagnostics.describeMotionTrail());
            return;
        }
        succeedAndDiscard(helper, guard).run();
    }

    /**
     * Сдвиг после удара: до первого удара — прочерк, после удара считается от
     * точки удара до текущей позиции.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100)
    public static void diagnostics_post_hit_displacement(GameTestHelper helper) {
        platform(helper);
        BaseGuardianEntity guard = spawnGuardian(helper);
        GuardianDiagnostics diagnostics = guard.diagnostics();

        if (!"-".equals(diagnostics.describePostHitDisplacement(guard))) {
            helper.fail("до удара уже есть сдвиг: "
                    + diagnostics.describePostHitDisplacement(guard));
            return;
        }

        diagnostics.noteHurt(guard);
        guard.setPos(guard.getX() + 0.75D, guard.getY(), guard.getZ());
        String moved = diagnostics.describePostHitDisplacement(guard);
        if (!moved.startsWith("moved=0.750")) {
            helper.fail("сдвиг после удара: " + moved);
            return;
        }
        succeedAndDiscard(helper, guard).run();
    }

    /**
     * Ограничители частоты логов: сброс навигации пишется не чаще кулдауна,
     * источник прыжка — тоже.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100)
    public static void diagnostics_log_cooldowns(GameTestHelper helper) {
        platform(helper);
        BaseGuardianEntity guard = spawnGuardian(helper);
        GuardianDiagnostics diagnostics = guard.diagnostics();

        if (!diagnostics.shouldLogNavReset(0)) {
            helper.fail("первый сброс навигации не прошёл ограничитель");
            return;
        }
        diagnostics.markNavResetLogged(0);
        if (diagnostics.shouldLogNavReset(1)) {
            helper.fail("сброс навигации записан повторно внутри кулдауна");
            return;
        }
        if (!diagnostics.shouldLogNavReset(GuardianTuning.NAV_RESET_LOG_COOLDOWN)) {
            helper.fail("сброс навигации не пишется после кулдауна");
            return;
        }

        if (!diagnostics.consumeJumpSourceCooldown()) {
            helper.fail("первый источник прыжка не прошёл ограничитель");
            return;
        }
        if (diagnostics.consumeJumpSourceCooldown()) {
            helper.fail("источник прыжка записан повторно внутри кулдауна");
            return;
        }
        for (int i = 0; i < GuardianTuning.JUMP_SOURCE_LOG_COOLDOWN; i++) {
            diagnostics.tickCooldowns();
        }
        if (!diagnostics.consumeJumpSourceCooldown()) {
            helper.fail("источник прыжка не пишется после кулдауна");
            return;
        }
        succeedAndDiscard(helper, guard).run();
    }

    /**
     * Снимок по требованию собирается целиком и не падает: он читает состояние
     * сущности и пишется в трассу даже при выключенной трассировке.
     */
    @GameTest(template = "empty3x3x3", timeoutTicks = 100)
    public static void diagnostics_snapshot_is_built(GameTestHelper helper) {
        platform(helper);
        BaseGuardianEntity guard = spawnGuardian(helper);
        guard.diagnostics().pushMotionTrail(true, guard.getY(), 0.0D, 0.0F, 0.0F,
                false, 0, 0, false);
        try {
            guard.diagnostics().dumpSnapshot(guard, "gametest");
        } catch (RuntimeException e) {
            helper.fail("снимок упал: " + e);
            return;
        }
        succeedAndDiscard(helper, guard).run();
    }

    private static void platform(GameTestHelper helper) {
        for (int x = 0; x <= 4; x++) {
            for (int z = 0; z <= 4; z++) {
                helper.getLevel().setBlock(helper.absolutePos(new BlockPos(x, 0, z)),
                        Blocks.STONE.defaultBlockState(), 3);
            }
        }
    }

    private static BaseGuardianEntity spawnGuardian(GameTestHelper helper) {
        // Прошлые сценарии файла оставляют стражей в тех же клетках.
        clearScene(helper);
        BaseGuardianEntity guard = EntityType.byString("survivalpoints:base_guardian")
                .map(type -> (BaseGuardianEntity) type.create(helper.getLevel()))
                .orElseThrow(() -> new IllegalStateException("base_guardian не зарегистрирован"));
        BlockPos pos = helper.absolutePos(new BlockPos(2, 1, 2));
        guard.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
        // Проверяется только диагностика: пусть страж стоит на месте.
        guard.setNoAi(true);
        helper.getLevel().addFreshEntity(guard);
        return guard;
    }

    private static void clearScene(GameTestHelper helper) {
        BlockPos from = helper.absolutePos(new BlockPos(-1, -2, -1));
        BlockPos to = helper.absolutePos(new BlockPos(5, 4, 5)).offset(1, 1, 1);
        AABB area = new AABB(from, to);
        for (BaseGuardianEntity leftover : helper.getLevel()
                .getEntitiesOfClass(BaseGuardianEntity.class, area)) {
            leftover.discard();
        }
    }

    private static Runnable succeedAndDiscard(GameTestHelper helper, BaseGuardianEntity guard) {
        return () -> {
            guard.discard();
            helper.succeed();
        };
    }
}
