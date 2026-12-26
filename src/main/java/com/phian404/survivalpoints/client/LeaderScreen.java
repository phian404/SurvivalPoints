package com.phian404.survivalpoints.client;

import com.phian404.survivalpoints.camp.leader.Delivery.Stage;
import com.phian404.survivalpoints.camp.leader.LeaderMenu;
import com.phian404.survivalpoints.client.render.Nameplates;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid = "survivalpoints", bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class LeaderScreen extends AbstractContainerScreen<LeaderMenu> {
    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> MenuScreens.register(LeaderMenu.TYPE.get(), LeaderScreen::new));
    }

    private enum Page { HOME, STOCK, JOB, CONFIRM }
    private Page page = Page.HOME;
    private Stage shown;
    private final Inventory inventory;
    private int row;

    public LeaderScreen(LeaderMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.inventory = inventory;
        imageWidth = 306;
        imageHeight = 224;
    }

    private Component tr(String key, Object... args) {
        return Component.translatable("leader.survivalpoints." + key, args);
    }

    private void answer(String key, Runnable action) {
        addRenderableWidget(Button.builder(tr(key), b -> action.run())
                .bounds(leftPos + 10, topPos + 150 + 22 * row++, 286, 20).build());
    }

    private void send(int id) {
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
    }

    @Override protected void init() {
        super.init();
        show(page);
    }

    @Override protected void containerTick() {
        if (menu.npc == null || !menu.npc.isAlive()) onClose();
        else if (shown != menu.stage()) show(Page.HOME);
    }

    private void show(Page next) {
        clearWidgets();
        page = next;
        row = 0;
        shown = menu.stage();
        switch (page) {
            case HOME -> {
                if (shown != Stage.CLOSED)
                    answer(shown == Stage.ACTIVE ? (menu.count(inventory) >= required() ? "bring" : "progress")
                            : "work", () -> show(Page.JOB));
                answer("ask", () -> show(Page.STOCK));
                answer("bye", this::onClose);
            }
            case STOCK -> answer("back", () -> show(Page.HOME));
            case CONFIRM -> {
                answer("yes", () -> send(LeaderMenu.CANCEL));
                answer("back", () -> show(Page.JOB));
            }
            case JOB -> {
                if (shown == Stage.OFFER) answer("accept", () -> send(LeaderMenu.ACCEPT));
                else answer("cancel", () -> show(Page.CONFIRM));
                answer(shown == Stage.OFFER ? "later" : "back", () -> show(Page.HOME));
                if (shown == Stage.ACTIVE) {
                    for (int i = 0; i < menu.rewards.length; i++) {
                        if (menu.rewards[i].isEmpty()) continue;
                        int choice = i;
                        addRenderableWidget(Button.builder(Component.empty(), b -> send(LeaderMenu.CLAIM + choice))
                                .bounds(leftPos + 99 + i * 39, topPos + 112, 36, 22).build());
                    }
                }
            }
        }
    }

    private int required() { return menu.bread ? 12 : 5; }

    private Component speech() {
        return switch (page) {
            case STOCK -> tr("stock", menu.food, menu.materials);
            case CONFIRM -> tr("confirm");
            case JOB -> tr(menu.bread ? "bread" : "leather");
            case HOME -> tr(switch (menu.result()) {
                case LeaderMenu.DONE -> "done";
                case LeaderMenu.CANCELLED -> "cancelled";
                default -> shown == Stage.CLOSED ? "tomorrow" : shown == Stage.ACTIVE ? "waiting" : "hello";
            });
        };
    }

    @Override protected void renderLabels(GuiGraphics g, int x, int y) {}

    @Override protected void renderBg(GuiGraphics g, float partial, int mx, int my) {
        if (menu.npc == null) return;
        int x = leftPos, y = topPos;
        g.fill(x, y, x + 306, y + 224, 0xff171717);
        g.fill(x+1, y+1, x+305, y+223, 0xff555555);
        g.fill(x+1, y+1, x+303, y+221, 0xffffffff);
        g.fill(x+3, y+3, x+303, y+221, 0xffc6c6c6);
        g.fill(x+9, y+26, x+92, y+143, 0xffffffff);
        g.fill(x+9, y+26, x+91, y+142, 0xff373737);
        g.fill(x+10, y+27, x+91, y+142, 0xff707070);
        g.drawString(font, Nameplates.decorate(menu.npc, Component.literal(
                font.plainSubstrByWidth(menu.npc.getName().getString(), 132))), x+11, y+10, 0x303030, false);
        String camp = font.plainSubstrByWidth(title.getString(), 132);
        g.drawString(font, camp, x+295-font.width(camp), y+10, 0x494949, false);
        g.enableScissor(x+10, y+27, x+91, y+142);
        Nameplates.preview(() -> InventoryScreen.renderEntityInInventoryFollowsMouse(g, x+50, y+135, 48,
                (x+50-mx)*0.25f, (y+53-my)*0.25f, menu.npc));
        g.disableScissor();
        int top = y+31;
        if (page == Page.JOB) {
            g.drawString(font, tr(menu.bread ? "food" : "gear"), x+101, top, 0x603719, false);
            top += 13;
            g.renderItem(new ItemStack(menu.supply()), x+101, y+76);
            g.drawString(font, menu.count(inventory) + "/" + required(), x+123, y+81, 0x333333, false);
            g.drawString(font, tr(shown == Stage.ACTIVE ? "choose" : "reward"), x+101, y+100, 0x333333, false);
            if (menu.result() > 0 && menu.result() <= LeaderMenu.UNAVAILABLE)
                g.drawString(font, tr("error" + menu.result()), x+11, y+201, 0x922222, false);
        }
        for (var line : font.split(speech(), 190)) {
            g.drawString(font, line, x+101, top, 0x303030, false);
            top += 10;
        }
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g);
        super.render(g, mx, my, partial);
        if (page != Page.JOB) return;
        ItemStack hover = ItemStack.EMPTY;
        for (int i = 0; i < menu.rewards.length; i++) {
            ItemStack stack = menu.rewards[i];
            if (stack.isEmpty()) continue;
            int x = leftPos + 109 + i * 39, y = topPos + 115;
            g.renderItem(stack, x, y);
            g.renderItemDecorations(font, stack, x, y);
            if (mx >= x-10 && mx < x+26 && my >= y-3 && my < y+19) hover = stack;
        }
        if (!hover.isEmpty()) g.renderTooltip(font, hover, mx, my);
    }
}
