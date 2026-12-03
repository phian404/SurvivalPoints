package com.phian404.survivalpoints.camp.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CampModuleFootprintTest {

    @Test
    void farm_template_of_nine_covers_nine_columns_around_center() {
        CampModuleFootprint.Bounds bounds = CampModuleFootprint.centered(100, 40, 8, 8);

        assertEquals(96, bounds.minX());
        assertEquals(104, bounds.maxX());
        assertEquals(36, bounds.minZ());
        assertEquals(44, bounds.maxZ());
        assertEquals(9, bounds.width());
        assertEquals(9, bounds.depth());
    }

    @Test
    void center_column_belongs_to_footprint() {
        CampModuleFootprint.Bounds bounds = CampModuleFootprint.centered(0, 0, 4, 4);

        assertTrue(bounds.contains(0, 0));
        assertTrue(bounds.contains(-2, 2));
        assertFalse(bounds.contains(3, 0));
        assertFalse(bounds.contains(0, -3));
    }

    @Test
    void odd_span_puts_extra_column_east_and_south() {
        CampModuleFootprint.Bounds bounds = CampModuleFootprint.centered(10, 10, 5, 5);

        assertEquals(8, bounds.minX());
        assertEquals(13, bounds.maxX());
        assertEquals(6, bounds.width());
        assertEquals(8, bounds.minZ());
        assertEquals(13, bounds.maxZ());
    }

    @Test
    void zero_span_is_single_column() {
        CampModuleFootprint.Bounds bounds = CampModuleFootprint.centered(-7, 12, 0, 0);

        assertEquals(1, bounds.width());
        assertEquals(1, bounds.depth());
        assertTrue(bounds.contains(-7, 12));
    }
}
