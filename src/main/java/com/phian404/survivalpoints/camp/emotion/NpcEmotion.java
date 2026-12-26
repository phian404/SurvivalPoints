package com.phian404.survivalpoints.camp.emotion;

/** Visual-only camp NPC reactions. Wire IDs are independent of declaration order. */
public enum NpcEmotion {
    NONE(0, 0),
    BORED(1, 24),
    ALERT(2, 18),
    ANGRY(3, 26),
    RELOAD(4, 0);

    private static final int TYPE_BITS = 3;
    private static final int TYPE_MASK = (1 << TYPE_BITS) - 1;
    private static final int START_TICK_MODULUS = 1 << 27;
    private static final int START_TICK_MASK = START_TICK_MODULUS - 1;
    private final int id;
    private final int durationTicks;

    NpcEmotion(int id, int durationTicks) {
        this.id = id;
        this.durationTicks = durationTicks;
    }

    /** A duration of zero is a continuous effect driven by the server (or NONE). */
    public int durationTicks() {
        return durationTicks;
    }

    int pack(long startTick) {
        return (((int) startTick & START_TICK_MASK) << TYPE_BITS) | id;
    }

    public static int startTick(int packed) {
        return packed >>> TYPE_BITS;
    }

    /**
     * Elapsed ticks in the shared level clock. The half-period guard accommodates a
     * client clock just behind the server, including when the low bits have wrapped.
     */
    public static int ageTicks(long currentGameTime, int wrappedStartTick) {
        int elapsed = ((int) currentGameTime - wrappedStartTick) & START_TICK_MASK;
        return elapsed < (START_TICK_MODULUS >>> 1) ? elapsed : 0;
    }

    public static NpcEmotion fromPacked(int packed) {
        return switch (packed & TYPE_MASK) {
            case 1 -> BORED;
            case 2 -> ALERT;
            case 3 -> ANGRY;
            case 4 -> RELOAD;
            default -> NONE;
        };
    }
}
