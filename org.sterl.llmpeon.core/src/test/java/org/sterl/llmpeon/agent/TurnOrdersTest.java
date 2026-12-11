package org.sterl.llmpeon.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.sterl.llmpeon.agent.model.ContextInput;

class TurnOrdersTest {
    // context-architecture Turn-Schnappschuss
    @Test
    void snapshotKeepsOrderAndDuplicatesWhileClearDropsOnlyWaiting() {
        var orders = new TurnOrders();
        var first = new ContextInput("first", "body");
        var second = new ContextInput("second", "body");
        orders.add(first);
        orders.add(first);
        orders.add(second);
        orders.beginTurn();
        assertThat(orders.snapshot()).containsExactly(first, first, second);
        orders.add(second);
        orders.clear();
        assertThat(orders.snapshot()).containsExactly(first, first, second);
        orders.endTurn();
        assertThat(orders.snapshot()).isEmpty();
        orders.beginTurn();
        assertThat(orders.snapshot()).isEmpty();
    }

    // context-architecture Turn-Schnappschuss
    @Test
    void concurrentAddAndBeginTurnLoseNothing() throws Exception {
        var orders = new TurnOrders();
        var expected = new ArrayList<ContextInput>();
        for (int i = 0; i < 50000; i++) expected.add(new ContextInput("order " + i, "body"));
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var producer = executor.submit(() -> {
                start.await();
                expected.forEach(orders::add);
                return null;
            });
            var consumer = executor.submit(() -> {
                start.await();
                var delivered = new ArrayList<ContextInput>();
                for (int i = 0; i < 500; i++) {
                    orders.beginTurn();
                    delivered.addAll(orders.snapshot());
                    orders.endTurn();
                }
                return delivered;
            });
            start.countDown();
            producer.get(30, TimeUnit.SECONDS);
            List<ContextInput> delivered = consumer.get(30, TimeUnit.SECONDS);
            orders.beginTurn();
            delivered.addAll(orders.snapshot());
            assertThat(delivered).containsExactlyElementsOf(expected);
        }
    }
}
