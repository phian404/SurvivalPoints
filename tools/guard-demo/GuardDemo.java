package com.phian404.survivalpoints.demo;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.CampTuning;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSchedule;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.ai.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid="survivalpoints", value=Dist.CLIENT)
public final class GuardDemo {
    private static volatile String world;
    private static volatile boolean ready;
    private static GuardDemo scene;

    @SubscribeEvent
    public static void client(TickEvent.ClientTickEvent e) {
        if (!Boolean.getBoolean("sp.guardDemo") || e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (world == null && mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            world = "GuardDemo-" + java.util.UUID.randomUUID();
            GameRules rules = new GameRules();
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
            rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            LevelSettings settings = new LevelSettings(world, GameType.CREATIVE, false,
                    Difficulty.PEACEFUL, true, rules, WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel(world, settings,
                    new WorldOptions(42L, false, false), registry -> registry
                    .registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                    .value().createWorldDimensions());
        }
        ready = world != null && mc.player != null && mc.screen == null && mc.getOverlay() == null
                && mc.isWindowActive();
    }

    @SubscribeEvent
    public static void server(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !ready || e.getServer().isDedicatedServer()
                || !world.equals(e.getServer().getWorldData().getLevelName())) return;
        ServerLevel level = e.getServer().overworld();
        if (level.players().isEmpty()) return;
        if (scene == null) scene = new GuardDemo();
        if (!scene.finished && (scene.player == null || scene.player == level.players().get(0)))
            scene.tick(level, level.players().get(0));
    }

    private ServerPlayer player;
    private BaseGuardianEntity guard;
    private BlockPos gate;
    private CampRecord camp;
    private CampRestGoal rest;
    private GuardPostGoal post;
    private boolean open, finished, evening, night, gateDuty, resting, settled, climbing;
    private int ticks, arrived, sunset;

    private void say(String text) {
        player.sendSystemMessage(Component.literal("§6[Страж] §f" + text));
        System.out.println("[GuardDemo] " + ticks + " " + text);
    }

    private void view(Vec3 target, Vec3 offset) {
        Vec3 eye = target.add(offset);
        player.teleportTo(player.serverLevel(), eye.x, eye.y - player.getEyeHeight(), eye.z,
                (float)Math.toDegrees(Math.atan2(offset.x, -offset.z)),
                (float)Math.toDegrees(Math.atan2(offset.y, offset.horizontalDistance())));
    }

    private void setup(ServerLevel level) {
        level.setDayTime(11500);
        player.setGameMode(GameType.SPECTATOR);
        camp = CampManager.createCamp(level, new BlockPos(0,-60,0), null,
                "Дозор", CampTuning.CAMP_DEFAULT_RADIUS);
        if (camp == null || camp.getGatePos() == null) {
            say("Не удалось построить лагерь с калиткой.");
            finished = true;
            return;
        }
        gate = camp.getGatePos();
        guard = level.getEntitiesOfClass(BaseGuardianEntity.class, new AABB(gate).inflate(60))
                .stream().findFirst().orElse(null);
        if (guard == null) {
            say("В лагере нет стража.");
            finished = true;
            return;
        }
        for (var wrapped : guard.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof CampRestGoal g) rest = g;
            if (wrapped.getGoal() instanceof GuardPostGoal g) post = g;
        }
        Vec3 inward = Vec3.atCenterOf(camp.getCenter()).subtract(Vec3.atCenterOf(gate)).multiply(1,0,1).normalize();
        for (int i = 5; i >= 2; i--) {
            BlockPos p = BlockPos.containing(Vec3.atBottomCenterOf(gate).add(inward.scale(i)));
            Vec3 pos = Vec3.atBottomCenterOf(p);
            if (level.getBlockState(p.below()).isSolid() && level.noCollision(guard,
                    guard.getBoundingBox().move(pos.subtract(guard.position())))) {
                guard.moveTo(pos.x, pos.y, pos.z);
                break;
            }
        }
        guard.setGlowingTag(true);
        view(Vec3.atCenterOf(gate), inward.scale(4).add(-inward.z*8,6,inward.x*8));
        open = level.getBlockState(gate).getValue(DoorBlock.OPEN);
        say("День. Страж подсвечен. Наблюдай в свободном полёте.");
    }

    private void tick(ServerLevel level, ServerPlayer observer) {
        player = observer;
        if (++ticks == 1) setup(level);
        if (finished || ticks == 1) return;
        if (!guard.isAlive() || ticks > 3600) {
            say("Показ остановлен. Ночной пост не занят.");
            finished = true;
            return;
        }
        String goals = guard.getActiveGoalNames();
        if (ticks % 100 == 0) System.out.println("[GuardDemo] " + ticks + " " + guard.position() + " " + goals);
        boolean nowOpen = level.getBlockState(gate).getOptionalValue(DoorBlock.OPEN).orElse(open);
        if (open != nowOpen) {
            open = nowOpen;
            say(open ? "Калитка открылась." : camp.isInsideCourtyard(guard.blockPosition())
                    ? "Калитка закрылась. Страж во дворе." : "Калитка закрылась, но страж остался снаружи!");
        }
        if (!evening) {
            if (!gateDuty && goals.contains("CampGateDutyGoal")) {
                gateDuty = true;
                say("Страж идёт открыть калитку.");
            }
            if (!resting && goals.contains("GuardPostGoal")) {
                resting = true;
                say("Страж направляется на дневной пост.");
            }
            if (arrived == 0 && post.isAtPost()) {
                arrived = ticks;
                say("Дневной пост занят.");
            }
            if (arrived > 0 && ticks >= arrived + 180 || ticks >= 700) {
                if (arrived == 0) say("Страж не успел занять дневной пост.");
                evening = true;
                gateDuty = resting = false;
                sunset = ticks;
                level.setDayTime(CampSchedule.EVENING_START);
                say("Наступил вечер. Дневная смена окончена.");
            }
        } else if (!night) {
            level.setDayTime(CampSchedule.EVENING_START + ticks - sunset);
            if (!gateDuty && goals.contains("CampGateDutyGoal")) {
                gateDuty = true;
                say("Страж идёт к калитке, чтобы закрыть её изнутри.");
            }
            if (!resting && rest.getMode() != null && (goals.contains("CampRestGoal")
                    || guard.isEveningRestWandering() && goals.contains("CampWanderGoal"))) {
                resting = true;
                say(switch (rest.getMode()) {
                    case CAMPFIRE -> "Страж выбрал отдых у костра и идёт к нему.";
                    case TENT -> "Страж пошёл спать в палатку.";
                    case WANDER -> "Страж вышел на прогулку по лагерю.";
                });
                BlockPos spot = rest.getSpot();
                if (spot != null) view(Vec3.atCenterOf(spot), new Vec3(6,5,5));
            }
            if (!settled && (rest.isRestSitting() || rest.isSleeping())) {
                settled = true;
                say(rest.isSleeping() ? "Страж уснул." : "Страж сел у костра.");
            }
            if (CampSchedule.of(level) == CampSchedule.NIGHT) {
                night = true;
                arrived = 0;
                level.setDayTime(14000);
                say("Наступила ночь. Отдых завершён.");
            }
        } else {
            if (arrived == 0 && goals.contains("GuardPostGoal") && post.getPost() != null) {
                arrived = ticks;
                say("Страж направляется на ночной пост.");
                view(Vec3.atCenterOf(post.getPost().getPos()).add(0,-2,0), new Vec3(7,5,7));
            }
            if (!climbing && guard.onClimbable() && guard.getDeltaMovement().y > 0) {
                climbing = true;
                say("Страж поднимается по лестнице.");
            }
            if (arrived != 0 && post.isAtPost()) {
                say("Страж занял ночной пост. Начинается дозор.");
                finished = true;
            }
        }
    }
}