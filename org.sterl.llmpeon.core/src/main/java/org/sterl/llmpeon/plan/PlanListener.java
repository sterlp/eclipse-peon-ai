package org.sterl.llmpeon.plan;

public interface PlanListener {
    PlanListener NONE = new PlanListener() {};

    default void saved() {}
    default void archived() {}
}
