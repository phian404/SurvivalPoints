package com.phian404.survivalpoints.camp.leader;

import java.util.UUID;

public record Delivery(long day, boolean bread, Stage stage) {
    public enum Stage { OFFER, ACTIVE, CLOSED }

    public static Delivery current(Delivery previous, UUID camp, UUID player, long day, boolean hungry) {
        if (previous != null && (previous.stage == Stage.ACTIVE || previous.day >= day)) return previous;
        int roll = Math.floorMod(java.util.Objects.hash(camp, player, day), 4);
        return new Delivery(day, roll < (hungry ? 3 : 1), Stage.OFFER);
    }

    public int required() {
        return bread ? 12 : 5;
    }
}
