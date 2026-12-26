package com.phian404.survivalpoints.camp.leader;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.phian404.survivalpoints.camp.leader.Delivery.Stage.*;

class DeliveryTest {
    private final UUID camp = new UUID(1, 2), player = new UUID(3, 4);

    @Test void rollover() {
        for (var stage : Delivery.Stage.values()) {
            var job = new Delivery(1, true, stage);
            assertSame(job, Delivery.current(job, camp, player, 1, false));
            var next = Delivery.current(job, camp, player, 2, false);
            if (stage == ACTIVE) assertSame(job, next);
            else assertEquals(new Delivery(2, next.bread(), OFFER), next);
        }
    }

    @Test void shortageIncreasesBreadOffers() {
        int hungry = 0, stocked = 0;
        for (int day = 0; day < 4; day++) {
            if (Delivery.current(null, camp, player, day, true).bread()) hungry++;
            if (Delivery.current(null, camp, player, day, false).bread()) stocked++;
        }
        assertEquals(3, hungry);
        assertEquals(1, stocked);
    }
}
