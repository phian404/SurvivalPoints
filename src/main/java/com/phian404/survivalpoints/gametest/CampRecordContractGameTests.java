package com.phian404.survivalpoints.gametest;

import com.phian404.survivalpoints.camp.layout.CampShape;
import com.phian404.survivalpoints.camp.model.CampPost;
import com.phian404.survivalpoints.camp.model.CampRecord;
import com.phian404.survivalpoints.camp.model.CampRelation;
import java.util.List;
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

    @GameTest(template = "empty3x3x3", timeoutTicks = 100, batch = "campRecordContract")
    public static void courtyard_shape_survives_round_trip(GameTestHelper helper) {
        BlockPos center = helper.absolutePos(new BlockPos(1, 1, 1));
        CampRecord camp = new CampRecord("gametest_courtyard", center, 8, null);
        // Двор уже не квадрат: полоса застройки сверху и площадка костра снизу.
        camp.setCourtyard(CampShape.of(List.of(
                new CampShape.Rect(0, 0, 17, 6),
                new CampShape.Rect(5, 6, 9, 9))));

        expectInside(camp, center, 4, 3, true, "полоса застройки");
        expectInside(camp, center, 9, 10, true, "площадка костра");
        expectInside(camp, center, 15, 10, false, "пустой юго-восток");
        expectInside(camp, center, 8, 16, false, "за южным краем");

        CampRecord restored = CampRecord.load(camp.save());
        expectInside(restored, center, 4, 3, true, "полоса застройки после загрузки");
        expectInside(restored, center, 9, 10, true, "площадка костра после загрузки");
        expectInside(restored, center, 15, 10, false, "юго-восток после загрузки");
        expectInside(restored, center, 8, 16, false, "юг после загрузки");
        helper.succeed();
    }

    @GameTest(template = "empty3x3x3", timeoutTicks = 100, batch = "campRecordContract")
    public static void courtyard_is_square_for_old_records(GameTestHelper helper) {
        BlockPos center = helper.absolutePos(new BlockPos(1, 1, 1));
        CampRecord camp = new CampRecord("gametest_legacy", center, 8, null);
        expectInside(camp, center, 8, 8, true, "старый двор в центре");
        expectInside(camp, center, 16, 16, true, "старый двор в углу");
        expectInside(camp, center, 17, 16, false, "старый двор за краем");
        helper.succeed();
    }

    /** Клетка {@code (dx, dz)} формы: смещение от центра плюс радиус. */
    private static void expectInside(CampRecord camp, BlockPos center, int dx, int dz,
                                     boolean inside, String what) {
        BlockPos pos = new BlockPos(center.getX() + dx - camp.getRadius(),
                center.getY(), center.getZ() + dz - camp.getRadius());
        if (camp.isInsideCourtyard(pos) != inside) {
            throw new IllegalStateException(what + ": ожидалось inside=" + inside
                    + ", клетка " + dx + "," + dz);
        }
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
