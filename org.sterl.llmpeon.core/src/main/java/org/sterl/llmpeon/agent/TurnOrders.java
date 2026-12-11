package org.sterl.llmpeon.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.sterl.llmpeon.agent.model.ContextInput;

final class TurnOrders {
    private final Object monitor = new Object();
    private final List<ContextInput> waiting = new ArrayList<>();
    private volatile List<ContextInput> snapshot = List.of();

    void add(ContextInput order) {
        synchronized (monitor) {
            waiting.add(Objects.requireNonNull(order, "order"));
        }
    }

    void beginTurn() {
        synchronized (monitor) {
            snapshot = List.copyOf(waiting);
            waiting.clear();
        }
    }

    void endTurn() {
        snapshot = List.of();
    }

    List<ContextInput> snapshot() {
        return snapshot;
    }

    void clear() {
        synchronized (monitor) {
            waiting.clear();
        }
    }
}
