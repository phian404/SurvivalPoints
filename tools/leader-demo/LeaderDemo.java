package com.phian404.survivalpoints.demo;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.CampTuning;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.client.LeaderScreen;
import com.phian404.survivalpoints.camp.leader.Delivery;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import com.phian404.survivalpoints.entity.BaseSurvivorEntity;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;

import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid="survivalpoints", value=Dist.CLIENT)
public final class LeaderDemo {
    private static volatile String world;
    private static volatile boolean ready;
    private static boolean initialized;
    private static volatile int leaderId = -1;
    private static int frame;
    private static final boolean CAPTURE = Boolean.getBoolean("sp.captureLeader");

    @SubscribeEvent
    public static void client(TickEvent.ClientTickEvent e) {
        if (!Boolean.getBoolean("sp.leaderDemo") || e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (world == null && mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            world = "LeaderDemo-" + java.util.UUID.randomUUID();
            GameRules rules = new GameRules();
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
            rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            LevelSettings settings = new LevelSettings(world, GameType.SURVIVAL, false,
                    Difficulty.PEACEFUL, true, rules, WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel(world, settings,
                    new WorldOptions(42L, false, false), registry -> registry
                    .registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                    .value().createWorldDimensions());
        }
        ready = world != null && mc.player != null && mc.screen == null && mc.getOverlay() == null;
        if (CAPTURE && mc.player != null && leaderId >= 0 && mc.level != null && mc.getOverlay() == null
                && mc.getSingleplayerServer() != null
                && world.equals(mc.getSingleplayerServer().getWorldData().getLevelName())
                && mc.level.getEntity(leaderId) instanceof BaseSurvivorEntity leader && leader.hasBronzeStar()) {
            capture(mc, leader);
        }
    }

    private static void capture(Minecraft mc, BaseSurvivorEntity leader) {
        if (++frame % 30 != 0 || frame > 210) return;
        int step = frame / 30;
        Screenshot.grab(mc.gameDirectory, "leader-" + step + ".png", mc.getMainRenderTarget(),
                message -> System.out.println("[LeaderDemo] " + message.getString()));
        if (step == 1) {
            mc.gameMode.interact(mc.player, leader, net.minecraft.world.InteractionHand.MAIN_HAND);
        } else if (step <= 5 && mc.screen instanceof LeaderScreen screen) {
            var buttons = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast).toList();
            buttons.get(step == 5 ? buttons.size() - 1 : 0).onPress();
        } else if (step == 6 && mc.screen instanceof LeaderScreen screen) {
            screen.onClose();
        } else if (step == 7) {
            System.out.println("[LeaderDemo] reward=" + mc.player.getInventory().items);
        }
    }

    @SubscribeEvent
    public static void server(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !ready || e.getServer().isDedicatedServer()
                || !world.equals(e.getServer().getWorldData().getLevelName())) return;
        ServerLevel level = e.getServer().overworld();
        if (level.players().isEmpty()) return;
        if (initialized) return;
        initialized = true;
        ServerPlayer player = level.players().get(0);
        level.setDayTime(3000);
        BlockPos center = new BlockPos(0, -60, 0);
        CampRecord camp = CampManager.createCamp(level, center, null, "Рассвет", CampTuning.CAMP_DEFAULT_RADIUS);
        if (camp == null) throw new IllegalStateException("No demo camp");
        BaseSurvivorEntity npc = level.getEntitiesOfClass(BaseSurvivorEntity.class, new AABB(center).inflate(64))
                .stream().filter(n -> n.getIdentityId().equals(camp.getLeaderIdentityId())).findFirst().orElseThrow();
        camp.setDelivery(player.getUUID(), new Delivery(0, false,
                Delivery.Stage.OFFER));
        CampManager.data(level).setDirty();
        player.getInventory().setItem(1, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.LEATHER, 5));
        for (BlockPos pos : BlockPos.spiralAround(camp.getCenter().atY(-60), 14,
                net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.SOUTH)) {
            if (!level.noCollision(new AABB(pos).expandTowards(0, 1, 3))
                    || !level.getBlockState(pos.below()).isSolid()
                    || !level.getBlockState(pos.south(3).below()).isSolid()) continue;
            npc.moveTo(pos.getX()+0.5, pos.getY(), pos.getZ()+0.5, 0, 0);
            player.teleportTo(level, npc.getX(), npc.getY(), npc.getZ()+3, 180, 6);
            leaderId = npc.getId();
            System.out.println("[LeaderDemo] " + world + " " + npc.getName().getString() + " " + pos);
            return;
        }
        throw new IllegalStateException("No demo viewpoint");
    }
}
