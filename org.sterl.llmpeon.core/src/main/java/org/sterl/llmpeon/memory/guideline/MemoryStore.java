package org.sterl.llmpeon.memory.guideline;

import java.util.List;
import java.util.Optional;

import org.sterl.llmpeon.shared.WorkspaceGuideline;

/**
 * Storage port for the {@link MemoryTool} — one store shared by all agents;
 * each agent gets its own tool and context item. Operations carry the full
 * batch; apply is atomic and ownership-tracked by the adapter.
 */
public interface MemoryStore {

    List<WorkspaceGuideline> read();

    Result apply(MemoryChange change);

    record Result(MemoryChange.Result change, Optional<String> status) {}
}
