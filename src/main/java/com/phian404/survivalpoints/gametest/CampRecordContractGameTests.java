package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.camp.model.CampPost;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampRelation;
import com.phian404.survivalpoints.camp.model.CampSavedData;
import com.phian404.survivalpoints.camp.model.CampSchedule;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Контракт коллекций {@link CampRecord}: наружу только чтение, а сохранение
 * и загрузка не зависят от этих представлений.
 *
 * <p>Проверяем ровно то, что легко сломать незаметно: попытка мутировать
 * через геттер падает, а данные после round-trip через NBT остаются на месте.
 */
@GameTestHolder("survivalpoints")
@PrefixGameTestTemplate(false)
public class CampRecordContractGameTests {

    @GameTest(template = "empty3x3x3", timeoutTicks = 100, batch = "campRecordContract")
    public static void collections_are_read_only_and_survive_round_trip(GameTestHelper helper) {
        BlockPos anchor = helper.absolutePos(new BlockPos(1, 1, 1));
        CampRecord camp = new CampRecord("gametest_contract", anchor, 8, null);
        camp.addPost(new CampPost(CampPost.Type.GATE, anchor, 0.0F));
        UUID neighbour = UUID.randomUUID();
        camp.setRelation(neighbour, CampRelation.FRIENDLY);

        expectReadOnly(() -> camp.getPosts().clear(), "getPosts");
        expectReadOnly(() -> camp.getPois().clear(), "getPois");
        expectReadOnly(() -> camp.getRelations().clear(), "getRelations");
        expectReadOnly(() -> camp.getGuardianPosts().clear(), "getGuardianPosts");
        expectReadOnly(() -> camp.getResidents().add(neighbour), "getResidents");
        expectReadOnly(() -> camp.getModuleSlots().clear(), "getModuleSlots");

        CompoundTag saved = camp.save();
        CampRecord restored = CampRecord.load(saved);
        if (restored.getPosts().size() != 1) {
            throw new IllegalStateException("после загрузки постов: " + restored.getPosts().size());
        }
        if (restored.getRelations().get(neighbour) != CampRelation.FRIENDLY) {
            throw new IllegalStateException("отношение не сохранилось: "
                    + restored.getRelations().get(neighbour));
        }
        helper.succeed();
    }

    private static void expectReadOnly(Runnable mutation, String getter) {
        try {
            mutation.run();
        } catch (UnsupportedOperationException expected) {
            return;
        }
        throw new IllegalStateException(getter + "() отдал изменяемую коллекцию");
    }
}
