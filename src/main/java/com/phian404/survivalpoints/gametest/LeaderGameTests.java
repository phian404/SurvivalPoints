package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.leader.*;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.entity.BaseSurvivorEntity;
import com.phian404.survivalpoints.entity.role.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.*;
import net.minecraftforge.gametest.*;
import static com.phian404.survivalpoints.camp.leader.Delivery.Stage.*;
import static com.phian404.survivalpoints.camp.leader.LeaderMenu.*;

@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class LeaderGameTests {
    private static BaseSurvivorEntity spawn(ServerLevel level, CampRecord camp, SurvivorRole role) {
        var npc = RoleAssignmentService.create(level, role, camp.getId(), null);
        npc.moveTo(camp.getCenter(), 0, 0);
        npc.setNoGravity(true);
        level.addFreshEntity(npc);
        camp.addResident(npc.getIdentityId());
        if (camp.getLeaderIdentityId() == null) camp.setLeaderIdentityId(npc.getIdentityId());
        return npc;
    }

    @GameTest(template = "empty3x3x3", batch = "leaderDelivery")
    public static void delivery(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(1, 1, 1));
        var camp = new CampRecord("A", pos, 4, null);
        var other = new CampRecord("B", pos.east(16), 4, null);
        CampManager.data(level).addCamp(camp);
        CampManager.data(level).addCamp(other);
        var first = spawn(level, camp, SurvivorRole.CIVILIAN);
        var second = spawn(level, camp, SurvivorRole.GUARDIAN);
        var third = spawn(level, other, SurvivorRole.CIVILIAN);
        var player = h.makeMockPlayer();
        var friend = h.makeMockPlayer();
        long day = level.getDayTime() / 24000;
        camp.setDelivery(player.getUUID(), new Delivery(day, false, OFFER));
        h.runAfterDelay(4, () -> {
            h.assertTrue(first.hasBronzeStar() && !second.hasBronzeStar() && third.hasBronzeStar(), "stars");
            player.setPos(first.position());
            var menu = new LeaderMenu(1, player.getInventory(), first, camp);
            h.assertTrue(menu.clickMenuButton(player, ACCEPT), "accept");
            h.assertTrue(CampRecord.load(camp.save()).delivery(player.getUUID(), day+1).stage() == ACTIVE, "save");
            h.assertTrue(other.delivery(player.getUUID(), day).stage() == OFFER
                    && camp.delivery(friend.getUUID(), day).stage() == OFFER, "independent");
            first.kill();
            h.assertTrue(!menu.stillValid(player), "death");
            h.runAfterDelay(4, () -> {
                h.assertTrue(second.hasBronzeStar() && third.hasBronzeStar(), "successor");
                player.setPos(second.position());
                var inv = player.getInventory();
                var active = new LeaderMenu(2, inv, second, camp);
                inv.setItem(0, new ItemStack(Items.LEATHER, 2));
                h.assertTrue(!active.clickMenuButton(player, CLAIM) && active.count(inv) == 2, "missing");
                for (int i = 0; i < 36; i++) inv.setItem(i, new ItemStack(Items.STONE, 64));
                inv.setItem(0, new ItemStack(Items.LEATHER, 6));
                h.assertTrue(!active.clickMenuButton(player, CLAIM) && active.count(inv) == 6, "full");
                inv.setItem(0, new ItemStack(Items.LEATHER, 2));
                inv.setItem(1, new ItemStack(Items.LEATHER, 3));
                h.assertTrue(!active.clickMenuButton(player, 99), "invalid");
                h.assertTrue(active.clickMenuButton(player, CLAIM) && !active.clickMenuButton(player, CLAIM)
                        && inv.countItem(Items.EMERALD) == 3 && active.count(inv) == 0
                        && camp.getMaterials() == 5, "exchange");
                active.removed(player);
                friend.setPos(second.position());
                var cancel = new LeaderMenu(3, friend.getInventory(), second, camp);
                h.assertTrue(cancel.clickMenuButton(friend, ACCEPT) && cancel.clickMenuButton(friend, CANCEL)
                        && camp.delivery(friend.getUUID(), day).stage() == CLOSED, "cancel");
                cancel.removed(friend);
                third.kill();
                h.assertTrue(other.getLeaderIdentityId() == null, "no successor");
                second.discard();
                CampManager.data(level).removeCamp(camp.getId());
                CampManager.data(level).removeCamp(other.getId());
                h.succeed();
            });
        });
    }
}
