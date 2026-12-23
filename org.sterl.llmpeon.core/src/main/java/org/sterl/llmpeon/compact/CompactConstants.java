package org.sterl.llmpeon.compact;

/**
 * Named markers of the compact lifecycle (ADR-0056.4) — single home, no scattered literals.
 */
public final class CompactConstants {

    /**
     * Marker of the re-inserted resume UserMessage after a compact (R-CC-9). Re-inserted
     * messages are STATE: never "real user text" for the stage-1 reduction, never a re-trigger
     * for a new compact.
     */
    public static final String REINSERT_MARKER = "Session compacted:";

    /**
     * Minimum history for a meaningful compact (R-CC-8): the compact hint and the auto-compact
     * gate only fire ABOVE this count; the SKIPPED_SMALL guard skips BELOW it. One constant,
     * three gates — no scattered literals.
     */
    public static final int MIN_COMPACT_MESSAGES = 3;

    public static final int HANDOVER_MIN_CHARS = 100;
    public static final String TOOL_NAME = "compactSession";
    public static final String COMPACT_SCHEDULED = "Compact scheduled.";
    public static final String COMPACT_ALREADY_SCHEDULED = "Compact already scheduled.";

    private CompactConstants() {}
}
