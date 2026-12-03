package org.sterl.llmpeon.memory.guideline;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.sterl.llmpeon.shared.WorkspaceGuideline;
import org.sterl.llmpeon.tool.ToolRoundCompletion;
import org.sterl.llmpeon.tool.ToolRoundKey;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

/**
 * Adds, replaces, removes or resets shared memory entries. All operations are
 * pending until the end of the tool round; the store is only called once per round.
 * The tool shares a {@link MemoryStore} with its associated {@link MemoryContextItem}.
 */
public final class MemoryTool extends org.sterl.llmpeon.tool.tools.AbstractTool {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final Set<String> TOOL_NAMES = Set.of("memoryAdd", "memoryReplace", "memoryRemove", "memoryReset");

    private final MemoryStore store;
    private final Clock clock;
    private final MemoryContextItem contextItem;
    private final ToolRoundKey<RoundState> roundKey;

    public MemoryTool(MemoryStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
        this.contextItem = new MemoryContextItem(store);
        this.roundKey = new ToolRoundKey<>(TOOL_NAMES);
    }

    public MemoryContextItem contextItem() {
        return contextItem;
    }

    @Override
    public boolean isEditTool() {
        return true;
    }

    // ---- tool methods ----

    @Tool("Add a new memory entry. Requires merge/replace when 200 entries are reached (shared workspace memory, changes pending until end of tool round).")
    public String memoryAdd(
            @P(name = "text", description = "Memory entry text") String text) {
        requireRequest();
        var trimmed = trimOrError(text);
        if (trimmed == null) return "Error: text must not be blank.";
        var round = roundState();
        var preview = round.preview();
        if (preview.size() >= MemoryChange.MAX_ENTRIES) {
            var response = MemoryFormat.format(preview)
                    + "\nCannot add: " + MemoryChange.MAX_ENTRIES + " entry limit reached. Merge or replace an existing entry.";
            contextItem.markRevisionShown(MemoryFormat.revisionOf(preview));
            return response;
        }
        var createdAt = LocalDate.now(clock).format(DATE);
        round.addPending(MemoryChange.add(trimmed, createdAt));
        var after = round.preview();
        return formatPreview(after);
    }

    @Tool("Replace an existing memory entry by its 1-based index (shared workspace memory, changes pending until end of tool round). Stale target: the index has moved since you last saw the list — read the current state first.")
    public String memoryReplace(
            @P(name = "index", description = "1-based index of the entry to replace") Integer index,
            @P(name = "text", description = "Replacement text") String text) {
        requireRequest();
        if (index == null) return "Error: index is required.";
        var trimmed = trimOrError(text);
        if (trimmed == null) return "Error: text must not be blank.";

        var round = roundState();
        // Stale check FIRST (UC-MEM-2: always show current listing when stale)
        var staleResponse = checkStale(round, "replace entry " + index);
        if (staleResponse != null) return staleResponse;

        var preview = round.preview();
        if (index < 1 || index > preview.size()) {
            return "Error: index " + index + " is out of range (1–" + preview.size() + ").";
        }

        if (preview.get(index - 1).text().equals(trimmed)) {
            return MemoryFormat.format(preview);
        }

        var currentRev = MemoryFormat.revisionOf(preview);
        round.addPending(MemoryChange.replace(index, trimmed, currentRev));
        var after = round.preview();
        return formatPreview(after);
    }

    @Tool("Remove a memory entry by its 1-based index (shared workspace memory, changes pending until end of tool round). Stale target: read the current list first.")
    public String memoryRemove(
            @P(name = "index", description = "1-based index of the entry to remove") Integer index) {
        requireRequest();
        if (index == null) return "Error: index is required.";

        var round = roundState();
        var staleResponse = checkStale(round, "remove entry " + index);
        if (staleResponse != null) return staleResponse;

        var preview = round.preview();
        if (index < 1 || index > preview.size()) {
            return "Error: index " + index + " is out of range (1–" + preview.size() + ").";
        }

        var currentRev = MemoryFormat.revisionOf(preview);
        round.addPending(MemoryChange.remove(index, currentRev));
        var after = round.preview();
        return formatPreview(after);
    }

    @Tool("Reset (clear) all memory entries — requires explicit user request (shared workspace memory, changes pending until end of tool round).")
    public String memoryReset() {
        requireRequest();
        var round = roundState();
        var staleResponse = checkStale(round, "reset");
        if (staleResponse != null) return staleResponse;

        var preview = round.preview();
        if (preview.isEmpty()) return "No memory entries to reset.";

        var currentRev = MemoryFormat.revisionOf(preview);
        round.addPending(MemoryChange.reset(currentRev));
        return "Memory reset pending until end of tool round.";
    }

    // ---- round state ----

    private RoundState roundState() {
        if (request == null) throw new IllegalStateException("No tool loop request — memory operations require a tool round.");
        return request.roundState(roundKey, () -> {
            List<WorkspaceGuideline> base;
            try {
                base = store.read();
            } catch (Exception e) {
                throw new RuntimeException("Failed to read memory store", e);
            }
            return new RoundState(base, store, contextItem);
        });
    }

    // ---- RoundState (package-private for tests) ----

    static final class RoundState implements ToolRoundCompletion {
        private final List<WorkspaceGuideline> freshBase;
        private final List<MemoryChange> pending = new ArrayList<>();
        private final MemoryStore store;
        private final MemoryContextItem contextItem;

        RoundState(List<WorkspaceGuideline> freshBase, MemoryStore store, MemoryContextItem contextItem) {
            this.freshBase = List.copyOf(freshBase);
            this.store = store;
            this.contextItem = contextItem;
        }

        /** Fresh store read at round start — used for stale detection. */
        List<WorkspaceGuideline> freshBase() {
            return freshBase;
        }

        /** Preview of current state including pending operations, computed via {@link MemoryChange#applyTo}. */
        List<WorkspaceGuideline> preview() {
            if (pending.isEmpty()) return freshBase;
            var merged = MemoryChange.merge(pending);
            return merged.applyTo(freshBase).entries();
        }

        void addPending(MemoryChange change) {
            pending.add(change);
        }

        @Override
        public Optional<String> complete() {
            if (pending.isEmpty()) return Optional.empty();
            var change = MemoryChange.merge(pending);
            var result = store.apply(change);
            var entries = result.change().entries();
            var status = result.status();

            contextItem.markRevisionShown(MemoryFormat.revisionOf(entries));

            var sb = new StringBuilder();
            sb.append(MemoryFormat.format(entries));
            if (!result.change().rejections().isEmpty()) {
                sb.append('\n');
                sb.append(String.join("\n", result.change().rejections()));
            }
            status.ifPresent(s -> {
                if (!s.isBlank()) sb.append('\n').append(s.strip());
            });
            return Optional.of(sb.toString());
        }
    }

    // ---- helpers ----

    private void requireRequest() {
        if (request == null) {
            throw new IllegalStateException("No tool loop request — memory operations require a tool round.");
        }
    }

    /** Returns trimmed text or null if blank — caller returns an error string, never throws. */
    private static String trimOrError(String text) {
        if (text == null || text.isBlank()) return null;
        return text.trim();
    }

    private static String formatPreview(List<WorkspaceGuideline> entries) {
        return MemoryFormat.format(entries)
                + "\nMemory change pending until end of tool round.";
    }

    /**
     * Checks whether the fresh store differs from the last shown revision (R-MEM-3).
     * Returns a rejection message (with current listing) if stale, null if ok.
     */
    private String checkStale(RoundState round, String opDescription) {
        var targetRev = contextItem.lastShownRevision();
        if (targetRev == null) {
            var preview = round.preview();
            return MemoryFormat.format(preview)
                    + "\nCannot " + opDescription + ": no current memory view. Read the list first.";
        }
        var freshRev = MemoryFormat.revisionOf(round.freshBase());
        if (!freshRev.equals(targetRev)) {
            var preview = round.preview();
            var response = MemoryFormat.format(preview)
                    + "\nCannot " + opDescription + ": the memory has changed since shown. "
                    + "Read the current state and try again.";
            contextItem.markRevisionShown(freshRev);
            return response;
        }
        return null;
    }
}
