package com.phian404.survivalpoints.camp.leader;

import com.phian404.survivalpoints.camp.CampManager;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.compat.tacz.GunInterop;
import com.phian404.survivalpoints.entity.BaseGuardianEntity;
import com.phian404.survivalpoints.entity.BaseSurvivorEntity;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.registries.*;

public final class LeaderMenu extends AbstractContainerMenu {
    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(ForgeRegistries.MENU_TYPES, "survivalpoints");
    public static final RegistryObject<MenuType<LeaderMenu>> TYPE =
            MENUS.register("leader", () -> IForgeMenuType.create(LeaderMenu::new));
    public static final int ACCEPT = 0, CANCEL = 1, CLAIM = 2;
    public static final int MISSING = 1, FULL = 2, UNAVAILABLE = 3, DONE = 4, CANCELLED = 5;
    public final BaseSurvivorEntity npc;
    public final boolean bread;
    public final int food, materials;
    public final ItemStack[] rewards;
    private final DataSlot stage = DataSlot.standalone();
    private final DataSlot result = DataSlot.standalone();
    private final CampRecord camp;
    private Delivery job;

    public static CampRecord leaderCamp(BaseSurvivorEntity npc) {
        if (!(npc.level() instanceof ServerLevel level) || npc.getCampId() == null || !npc.isAlive()) return null;
        CampRecord camp = CampManager.getCamp(level, npc.getCampId());
        return camp != null && !camp.isPersonal() && npc.getIdentityId().equals(camp.getLeaderIdentityId())
                ? camp : null;
    }

    private static boolean available(BaseSurvivorEntity npc, Player player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator()
                && player.level() == npc.level() && player.distanceToSqr(npc) <= 16
                && !npc.isSleeping() && npc.getTarget() == null && npc.hurtTime == 0
                && !(npc instanceof BaseGuardianEntity guard && guard.isRetreating());
    }

    public static boolean open(BaseSurvivorEntity npc, ServerPlayer player) {
        CampRecord camp = leaderCamp(npc);
        if (camp == null || !available(npc, player) || npc.talkingTo() != null) return false;
        Delivery offer = camp.delivery(player.getUUID(), Math.floorDiv(npc.level().getDayTime(), 24000L));
        NetworkHooks.openScreen(player, new SimpleMenuProvider((id, inv, owner) ->
                new LeaderMenu(id, inv, npc, camp), Component.literal(camp.getName())), buf -> {
            buf.writeInt(npc.getId()).writeBoolean(offer.bread()).writeInt(camp.getFood() + camp.getBread())
                    .writeInt(camp.getMaterials()).writeInt(offer.stage().ordinal());
            for (int i = 0; i < 5; i++) buf.writeItem(reward(i, offer.bread()));
        });
        return true;
    }

    public LeaderMenu(int id, Inventory inv, BaseSurvivorEntity npc, CampRecord camp) {
        super(TYPE.get(), id);
        this.npc = npc;
        this.camp = camp;
        food = camp.getFood() + camp.getBread();
        materials = camp.getMaterials();
        job = camp.delivery(inv.player.getUUID(), day());
        bread = job.bread();
        rewards = new ItemStack[5];
        for (int i = 0; i < rewards.length; i++) rewards[i] = reward(i, bread);
        addDataSlot(stage);
        addDataSlot(result);
        save(inv.player, job);
        npc.startConversation(inv.player);
    }

    private LeaderMenu(int id, Inventory inv, FriendlyByteBuf buf) {
        super(TYPE.get(), id);
        camp = null;
        npc = inv.player.level().getEntity(buf.readInt()) instanceof BaseSurvivorEntity entity ? entity : null;
        bread = buf.readBoolean();
        food = buf.readInt();
        materials = buf.readInt();
        addDataSlot(stage);
        addDataSlot(result);
        stage.set(buf.readInt());
        rewards = new ItemStack[5];
        for (int i = 0; i < rewards.length; i++) rewards[i] = buf.readItem();
    }

    private long day() {
        return Math.floorDiv(npc.level().getDayTime(), 24000L);
    }

    private void save(Player player, Delivery next) {
        job = next;
        stage.set(job.stage().ordinal());
        camp.setDelivery(player.getUUID(), job);
        CampManager.data((ServerLevel) npc.level()).setDirty();
    }

    public Delivery.Stage stage() { return Delivery.Stage.values()[stage.get()]; }
    public int result() { return result.get(); }
    public Item supply() { return bread ? Items.BREAD : Items.LEATHER; }
    public int count(Inventory inv) {
        return inv.items.stream().filter(s -> s.is(supply())).mapToInt(ItemStack::getCount).sum();
    }

    private static ItemStack reward(int index, boolean bread) {
        return switch (index) {
            case 0 -> new ItemStack(Items.EMERALD, bread ? 4 : 3);
            case 1 -> new ItemStack(Items.ARROW, 16);
            case 2 -> GunInterop.reward("9mm", 30);
            case 3 -> GunInterop.reward("556x45", 20);
            case 4 -> GunInterop.reward("762x39", 15);
            default -> ItemStack.EMPTY;
        };
    }

    @Override
    public boolean stillValid(Player player) {
        return npc != null && (player.level().isClientSide || (npc.talkingTo() == player
                && available(npc, player) && camp == leaderCamp(npc)
                && job.equals(camp.delivery(player.getUUID(), day()))));
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (npc != null && npc.talkingTo() == player) npc.startConversation(null);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }

    @Override
    public boolean clickMenuButton(Player player, int action) {
        if (camp == null || !stillValid(player)) return false;
        if (action == ACCEPT && stage() == Delivery.Stage.OFFER) {
            save(player, new Delivery(day(), bread, Delivery.Stage.ACTIVE));
            return true;
        }
        if (stage() != Delivery.Stage.ACTIVE) return false;
        if (action == CANCEL) {
            result.set(CANCELLED);
        } else {
            int index = action - CLAIM;
            if (index < 0 || index >= rewards.length) return false;
            ItemStack prize = reward(index, bread);
            if (prize.isEmpty() || !ItemStack.matches(prize, rewards[index])) return error(UNAVAILABLE);
            Inventory inv = player.getInventory();
            if (count(inv) < job.required()) return error(MISSING);
            if (!exchange(inv, prize)) return error(FULL);
            if (bread) camp.addBread(job.required());
            else camp.addMaterials(job.required());
            result.set(DONE);
            player.inventoryMenu.broadcastChanges();
        }
        save(player, new Delivery(day(), bread, Delivery.Stage.CLOSED));
        return true;
    }

    private boolean error(int code) {
        result.set(code);
        return false;
    }

    // Simulate both halves before touching inventory. A consumed stack can free a slot.
    private boolean exchange(Inventory inv, ItemStack prize) {
        int[] delta = new int[inv.items.size()];
        int needed = job.required(), left = prize.getCount();
        for (int i = 0; i < delta.length; i++) {
            ItemStack stack = inv.items.get(i);
            if (stack.is(supply())) {
                int take = Math.min(needed, stack.getCount());
                delta[i] = -take;
                needed -= take;
            } else if (ItemStack.isSameItemSameTags(stack, prize)) {
                delta[i] = Math.min(left, Math.max(0, stack.getMaxStackSize() - stack.getCount()));
                left -= delta[i];
            }
        }
        for (int i = 0; i < delta.length && left > 0; i++) {
            if (inv.items.get(i).getCount() + delta[i] == 0) {
                int amount = Math.min(left, prize.getMaxStackSize());
                delta[i] = amount;
                left -= amount;
            }
        }
        if (needed != 0 || left != 0) return false;
        for (int i = 0; i < delta.length; i++) {
            ItemStack stack = inv.items.get(i);
            if (delta[i] > 0 && !ItemStack.isSameItemSameTags(stack, prize))
                inv.setItem(i, prize.copyWithCount(delta[i]));
            else if (delta[i] != 0) stack.grow(delta[i]);
        }
        inv.setChanged();
        return true;
    }
}
