package org.sterl.llmpeon.memory.guideline;

import java.util.List;

import org.sterl.llmpeon.shared.WorkspaceGuideline;

/**
 * Common rendering and revision for tool responses and context items.
 * Package-private: only {@link MemoryTool} and {@link MemoryContextItem} use it.
 */
final class MemoryFormat {

    private MemoryFormat() {}

    /** Full listing: 1-based index, date, text — one line per entry (R-MEM-4). */
    static String format(List<WorkspaceGuideline> entries) {
        if (entries.isEmpty()) return "No memory entries.";
        var sb = new StringBuilder();
        for (int i = 0; i < entries.size(); i++) {
            var e = entries.get(i);
            sb.append(i + 1).append(". [").append(e.createdAt()).append("] ").append(e.text());
            if (i + 1 < entries.size()) sb.append('\n');
        }
        return sb.toString();
    }

    /** Revision of the given list. */
    static String revisionOf(List<WorkspaceGuideline> entries) {
        return MemoryChange.revisionOf(entries);
    }
}
