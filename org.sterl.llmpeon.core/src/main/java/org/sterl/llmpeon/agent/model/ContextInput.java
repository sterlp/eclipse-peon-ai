package org.sterl.llmpeon.agent.model;

import java.util.Objects;

/** A block the harness adds as turn context (AGENTS.md, selection, memory) — dropped by the compact, re-added fresh (R-TR-9). */
public final class ContextInput extends TaggedInput {

    public ContextInput(String name, String body) {
        super(headFor(name), Objects.requireNonNull(body, "body"));
    }

    public static String headFor(String name) {
        if (name == null) return CONTEXT_HEAD;
        if (name.isBlank()) throw new IllegalArgumentException("name must not be blank");
        return CONTEXT_PREFIX + name;
    }
}
