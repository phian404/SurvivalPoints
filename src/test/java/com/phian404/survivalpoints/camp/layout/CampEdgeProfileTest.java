package com.phian404.survivalpoints.camp.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CampEdgeProfileTest {

    @Test
    void blend_starts_at_courtyard_and_ends_at_terrain() {
        assertEquals(64, CampEdgeProfile.blendedSurfaceY(64, 70, 0.0D));
        assertEquals(70, CampEdgeProfile.blendedSurfaceY(64, 70, 1.0D));
        assertEquals(67, CampEdgeProfile.blendedSurfaceY(64, 70, 0.5D));
    }

    @Test
    void wall_keeps_minimal_exposure_above_outer_surface() {
        assertEquals(61, CampEdgeProfile.maxOuterY(64, 4));
        assertEquals(63, CampEdgeProfile.maxOuterY(64, 2));
    }

    @Test
    void cut_never_drops_more_than_one_block_per_ring() {
        int margin = 6;
        int courtyardY = 60;

        assertEquals(60, CampEdgeProfile.cutTargetY(courtyardY, 80, 1, margin));
        assertEquals(61, CampEdgeProfile.cutTargetY(courtyardY, 80, 2, margin));
        assertEquals(63, CampEdgeProfile.cutTargetY(courtyardY, 80, 4, margin));
    }

    @Test
    void cut_follows_blend_when_terrain_is_close() {
        int margin = 6;
        int courtyardY = 60;

        // t = 3/6 = 0.5, плавный профиль даёт 62 — он ниже ступени 62.
        assertEquals(62, CampEdgeProfile.cutTargetY(courtyardY, 64, 3, margin));
    }

    @Test
    void fill_follows_gentle_profile_towards_terrain() {
        int margin = 6;
        int courtyardY = 60;

        assertEquals(59, CampEdgeProfile.fillTargetY(courtyardY, 52, 1, margin));
        assertEquals(57, CampEdgeProfile.fillTargetY(courtyardY, 52, 2, margin));
        assertEquals(56, CampEdgeProfile.fillTargetY(courtyardY, 52, 3, margin));
    }

    @Test
    void fill_ends_at_terrain_level_on_last_ring() {
        int margin = 6;
        int courtyardY = 60;
        int naturalY = 52;

        assertEquals(naturalY, CampEdgeProfile.fillTargetY(courtyardY, naturalY, margin, margin));
    }

    @Test
    void flat_and_low_terrain_skips_transition() {
        assertTrue(CampEdgeProfile.skipsTransition(60, 59, 1));
        assertTrue(CampEdgeProfile.skipsTransition(60, 60, 1));
        assertFalse(CampEdgeProfile.skipsTransition(60, 56, 1));
    }
}
