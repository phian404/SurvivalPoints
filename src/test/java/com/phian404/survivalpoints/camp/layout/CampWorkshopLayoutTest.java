package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Комнаты мастерской: по модулю 5×5 на каждую, без вставки угловой заготовки.
 *
 * <p>Центры берутся от {@link CampModuleGrid.ModuleCell}, поэтому тест остаётся
 * верным при смене ширины модуля. Ключевое, что он держит: число модулей равно
 * числу комнат — ни одна комната не остаётся пустой и лишний модуль не
 * появляется.
 */
class CampWorkshopLayoutTest {

    private static final CampModuleGrid.Module ROOM = new CampModuleGrid.Module(
            CampModuleGrid.Kind.WORKSHOP, 0, 0, false);

    @Test
    void single_room_gets_one_module_at_its_centre() {
        List<CampWorkshopLayout.Placement> placements = CampWorkshopLayout.placements(
                List.of(cell(0, 0)));

        assertEquals(1, placements.size(), "одна комната — один модуль");
        assertEquals(CampModuleGrid.MODULE_WIDTH / 2, placements.get(0).x(),
                "модуль ставится в центр клетки");
        assertEquals(CampModuleGrid.MODULE_WIDTH / 2, placements.get(0).z());
    }

    @Test
    void straight_pair_gets_one_module_per_room() {
        CampModuleGrid.ModuleCell second = new CampModuleGrid.ModuleCell(
                new CampModuleGrid.Module(CampModuleGrid.Kind.WORKSHOP,
                        CampModuleGrid.PITCH, 0, false),
                CampModuleGrid.PITCH, 0);

        List<CampWorkshopLayout.Placement> placements = CampWorkshopLayout.placements(
                List.of(cell(0, 0), second));

        assertEquals(2, placements.size(), "две комнаты — два модуля");
        assertEquals(CampModuleGrid.PITCH + CampModuleGrid.MODULE_WIDTH / 2,
                placements.get(1).x(), "второй модуль сдвинут ровно на шаг сетки");
    }

    @Test
    void corner_of_three_rooms_gets_three_modules_without_a_corner_template() {
        List<CampWorkshopLayout.Placement> placements = CampWorkshopLayout.placements(
                List.of(cell(0, 0), cell(0, CampModuleGrid.PITCH),
                        cell(CampModuleGrid.PITCH, CampModuleGrid.PITCH)));

        assertEquals(3, placements.size(),
                "три комнаты — три модуля: угловая заготовка целиком не вставляется");
        assertEquals(3, placements.stream().distinct().count(), "точки не совпадают");
    }

    private static CampModuleGrid.ModuleCell cell(int x, int z) {
        return new CampModuleGrid.ModuleCell(ROOM, x, z);
    }
}
