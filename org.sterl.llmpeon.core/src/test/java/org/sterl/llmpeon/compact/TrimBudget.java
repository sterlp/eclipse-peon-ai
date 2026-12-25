package org.sterl.llmpeon.compact;

final class TrimBudget {
    private TrimBudget() {}

    static int forTarget(int target) {
        return target <= 6000 ? 2 * target : target + 6000;
    }
}
