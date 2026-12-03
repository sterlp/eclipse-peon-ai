package org.sterl.llmpeon.tool;

import java.util.Optional;

/**
 * A round-scoped completion hook — called exactly once at the end of a tool round
 * (success, cancel or error). Supplies optional extra text to append to the last
 * tool result of its registered name group.
 */
@FunctionalInterface
public interface ToolRoundCompletion {

    Optional<String> complete();
}
