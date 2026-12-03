package org.sterl.llmpeon.tool;

import java.util.Collections;
import java.util.Set;

/**
 * Typed identity key that binds a completion state class to a group of tool names.
 * Identity semantics — two keys are equal only if they are the same object.
 * Each tool instance owns its own key.
 *
 * @param <S> the {@link ToolRoundCompletion} state type this key creates
 */
public final class ToolRoundKey<S extends ToolRoundCompletion> {

    private final Set<String> toolNames;

    public ToolRoundKey(Set<String> toolNames) {
        this.toolNames = Collections.unmodifiableSet(Set.copyOf(toolNames));
        if (this.toolNames.isEmpty()) {
            throw new IllegalArgumentException("toolNames must not be empty");
        }
    }

    Set<String> toolNames() {
        return toolNames;
    }

    @Override
    public String toString() {
        return "ToolRoundKey[" + toolNames + "]";
    }
}
