package com.phian404.survivalpoints.camp.layout;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Комнаты мастерской по шаблонам: одиночная комната, прямая пара и буква Г.
 *
 * <p>Центры берутся от {@link CampModuleGrid.ModuleCell}, поэтому тест остаётся
 * верным при смене ширины модуля. Ключевое, что он держит: буква Г ставится
 * одним угловым шаблоном, а не тремя одиночными комнатами.
 */
class CampWorkshopLayoutTest {

    private static final CampModuleGrid.Module ROOM = new CampModuleGrid.Module(
            CampModuleGrid.Kind.WORKSHOP, 0, 0, false);

    @Test
    void single_room_gets_one_solo_template() {
        List<CampWorkshopLayout.Piece> pieces = CampWorkshopLayout.pieces(rooms(0, 0));

        assertEquals(1, pieces.size(), "одна комната — один шаблон");
        assertFalse(pieces.get(0).corner(), "одиночная комната не берёт угловой шаблон");
        assertEquals(CampModuleGrid.MODULE_WIDTH / 2, pieces.get(0).centerX());
    }

    @Test
    void straight_pair_gets_two_solo_templates() {
        CampModuleGrid.Module second = new CampModuleGrid.Module(
                CampModuleGrid.Kind.WORKSHOP, CampModuleGrid.PITCH, 0, false);
        List<CampWorkshopLayout.Piece> pieces = CampWorkshopLayout.pieces(
                List.of(new CampModuleGrid.ModuleCell(ROOM, 0, 0),
                        new CampModuleGrid.ModuleCell(second, CampModuleGrid.PITCH, 0)));

        assertEquals(2, pieces.size(), "две комнаты встык — два одиночных шаблона");
        assertTrue(pieces.stream().noneMatch(CampWorkshopLayout.Piece::corner));
    }

    @Test
    void corner_of_three_rooms_gets_one_corner_template_on_the_shared_post() {
        CampModuleGrid.Module south = new CampModuleGrid.Module(
                CampModuleGrid.Kind.WORKSHOP, 0, CampModuleGrid.PITCH, false);
        CampModuleGrid.Module southEast = new CampModuleGrid.Module(
                CampModuleGrid.Kind.WORKSHOP, CampModuleGrid.PITCH, CampModuleGrid.PITCH, false);

        List<CampWorkshopLayout.Piece> pieces = CampWorkshopLayout.pieces(
                List.of(new CampModuleGrid.ModuleCell(ROOM, 0, 0),
                        new CampModuleGrid.ModuleCell(south, 0, CampModuleGrid.PITCH),
                        new CampModuleGrid.ModuleCell(southEast, CampModuleGrid.PITCH,
                                CampModuleGrid.PITCH)));

        assertEquals(1, pieces.size(), "буква Г — один шаблон, а не три комнаты");
        CampWorkshopLayout.Piece piece = pieces.get(0);
        assertTrue(piece.corner(), "буква Г должна брать угловой шаблон");
        assertEquals(CampModuleGrid.MODULE_WIDTH / 2 + CampModuleGrid.PITCH / 2, piece.centerX(),
                "угловой шаблон центрируется на общей опоре трёх комнат");
        assertEquals(piece.centerX(), piece.centerZ(), "габарит углового шаблона квадратный");
        assertEquals(CampWorkshopLayout.CORNER_SPAN / 2, piece.centerX(),
                "угловой шаблон ставится от северо-западной клетки комнат");
    }

    private static List<CampModuleGrid.ModuleCell> rooms(int x, int z) {
        List<CampModuleGrid.ModuleCell> cells = new ArrayList<>();
        cells.add(new CampModuleGrid.ModuleCell(ROOM, x, z));
        return cells;
    }
}
