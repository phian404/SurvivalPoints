package com.phian404.survivalpoints.camp;

import com.phian404.survivalpoints.SurvivalPointsMod;
import com.phian404.survivalpoints.camp.block.CampGateBlock;
import com.phian404.survivalpoints.camp.block.TentBlock;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampSchedule;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Ограничение доступа к интерактивным блокам в чужих лагерях.
 *
 * <p>Владелец личного лагеря сохраняет доступ. Общие лагеря (owner == null)
 * считаются чужими для всех игроков. В творческом режиме ограничение не действует.
 *
 * <p>После гибели всех жителей ранее заселённый лагерь становится заброшенным,
 * и его хранилища доступны любому игроку. Лагерь, в котором NPC никогда
 * не создавались успешно, остаётся защищённым.
 *
 * <p>Защита определяется по возможностям блока, а не по списку конкретных
 * контейнеров: учитываются Container, меню блока и Forge ITEM_HANDLER.
 * Обычный верстак Minecraft — единственное исключение среди блоков с меню.
 */
@Mod.EventBusSubscriber(modid = SurvivalPointsMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CampAccessEvents {

    private static final Component DENIED_MESSAGE = Component.literal(
            "Вы не можете пользоваться этим в чужих лагерях"
    ).withStyle(ChatFormatting.RED);

    private static final Component NIGHT_DENIED_MESSAGE = Component.literal(
            "Лагерь закрыт, возвращайтесь утром"
    ).withStyle(ChatFormatting.RED);

    private static final ResourceLocation TACZ_GUN_SMITH_TABLE =
            new ResourceLocation("tacz", "gun_smith_table");
    private static final ResourceLocation TACZ_AMMO_WORKBENCH =
            new ResourceLocation("tacz", "ammo_workbench");

    private CampAccessEvents() {
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();

        if (player.level().isClientSide || player.isCreative()
                || !(player instanceof ServerPlayer serverPlayer)
                || !(player.level() instanceof ServerLevel level)) {
            return;
        }

        BlockPos pos = event.getPos();
        CampRecord camp = CampManager.findCampAt(level, pos);
        if (camp == null || serverPlayer.getUUID().equals(camp.getOwner())) {
            return;
        }

        // Разблокируем только лагерь, в котором действительно был хотя бы
        // один успешно созданный житель. Это не открывает лагеря, где спавн
        // населения не удался и список изначально остался пустым.
        if (camp.hasEverHadResidents() && camp.getResidents().isEmpty()) {
            return;
        }

        BlockState state = level.getBlockState(pos);
        if (!isRestrictedBlock(level, pos, state, event)) {
            return;
        }

        event.setCanceled(true);
        event.setUseBlock(net.minecraftforge.eventbus.api.Event.Result.DENY);
        event.setUseItem(net.minecraftforge.eventbus.api.Event.Result.DENY);
        serverPlayer.displayClientMessage(DENIED_MESSAGE, true);
    }

    /**
     * Ночью калитка заперта: открыть её вручную может только игрок в креативе.
     *
     * <p>Днём калитка свободна — её закрывает и открывает дежурный. Проверка
     * идёт по блоку, а не по лагерю: полотна {@link CampGateBlock} ставятся
     * только генератором лагеря, и ворота с калиткой наследуют его же.
     */
    @SubscribeEvent
    public static void onGateAtNight(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        if (player.level().isClientSide || player.isCreative()
                || !(player instanceof ServerPlayer serverPlayer)
                || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        BlockState state = level.getBlockState(event.getPos());
        if (!(state.getBlock() instanceof CampGateBlock)) {
            return;
        }
        if (CampSchedule.of(level) != CampSchedule.NIGHT) {
            return;
        }
        event.setCanceled(true);
        event.setUseBlock(net.minecraftforge.eventbus.api.Event.Result.DENY);
        event.setUseItem(net.minecraftforge.eventbus.api.Event.Result.DENY);
        serverPlayer.displayClientMessage(NIGHT_DENIED_MESSAGE, true);
    }

    /** Палатки заняты жителями: игрок с ними не взаимодействует (кроме креатива). */
    @SubscribeEvent
    public static void onTentUse(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        if (player.level().isClientSide || player.isCreative()
                || !(player instanceof ServerPlayer serverPlayer)
                || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        BlockPos pos = event.getPos();
        if (!(level.getBlockState(pos).getBlock() instanceof TentBlock)) {
            return;
        }
        if (CampManager.findCampAt(level, pos) == null) {
            return;
        }
        event.setCanceled(true);
        event.setUseBlock(net.minecraftforge.eventbus.api.Event.Result.DENY);
        event.setUseItem(net.minecraftforge.eventbus.api.Event.Result.DENY);
        serverPlayer.displayClientMessage(DENIED_MESSAGE, true);
    }

    private static boolean isRestrictedBlock(ServerLevel level, BlockPos pos,
                                             BlockState state,
                                             PlayerInteractEvent.RightClickBlock event) {
        // Разрешён только стандартный верстак Minecraft.
        if (state.is(Blocks.CRAFTING_TABLE)) {
            return false;
        }

        // Явная страховка для верстаков TaCZ: они блокируются даже если
        // конкретная версия мода не предоставляет стандартный MenuProvider.
        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (TACZ_GUN_SMITH_TABLE.equals(blockId) || TACZ_AMMO_WORKBENCH.equals(blockId)) {
            return true;
        }

        // Ванильные печи, коптильни и плавильные печи.
        if (state.getBlock() instanceof AbstractFurnaceBlock) {
            return true;
        }

        // Контейнерные BlockEntity (сундуки, бочки и большинство модовых хранилищ).
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity instanceof Container) {
            return true;
        }

        // Любой блок, открывающий собственное меню, закрыт по умолчанию.
        // Это покрывает модовые хранилища, печи и интерактивные рабочие станции.
        if (state.getMenuProvider(level, pos) != null) {
            return true;
        }

        // Дополнительная поддержка модовых хранилищ, реализованных через
        // Forge capability, но не через Container или MenuProvider.
        return blockEntity != null
                && (blockEntity.getCapability(ForgeCapabilities.ITEM_HANDLER, event.getFace()).isPresent()
                || blockEntity.getCapability(ForgeCapabilities.ITEM_HANDLER, null).isPresent());
    }
}
