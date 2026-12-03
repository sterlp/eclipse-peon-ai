package org.sterl.llmpeon.memory.guideline;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.sterl.llmpeon.agent.model.ContextInput;
import org.sterl.llmpeon.context.ContextItem;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.shared.WorkspaceGuideline;

/**
 * Per-agent dynamic context item: reads a shared {@link MemoryStore} fresh on every
 * {@link #render()}, emits a block with a stable UUID and a monotonically increasing
 * generation that changes only when the last-rendered content revision differs.
 * Dedup is by full rendered block (via existing {@code dedupKey() == null} contract),
 * so a change-back is re-sent while duplicate unchanged content is suppressed.
 *
 * <p>Synchronisation: render and markRevisionShown share a single monitor, preventing
 * torn revision/generation pairs (Plan §3).
 */
public final class MemoryContextItem implements ContextItem {

    private static final Logger log = LoggerFactory.getLogger(MemoryContextItem.class);
    private static final String HEAD_PREFIX = "context: memory#";
    private static final String LABEL = "Agent Memory";

    private final MemoryStore store;
    private final String itemUuid;

    private String lastRenderedRev;
    private String lastShownRev;
    private int generation = 1;

    public MemoryContextItem(MemoryStore store) {
        this.store = store;
        this.itemUuid = UUID.randomUUID().toString();
    }

    @Override
    public ContextInput render() {
        List<WorkspaceGuideline> entries;
        try {
            entries = store.read();
        } catch (Exception e) {
            log.warn("Memory store read failed — skipping context injection", e);
            return null;
        }

        if (entries == null || entries.stream().anyMatch(e -> e == null || e.text() == null || e.createdAt() == null)) {
            log.error("Memory store returned null or invalid entries — skipping context injection");
            return null;
        }

        var currentRev = MemoryFormat.revisionOf(entries);

        synchronized (this) {
            var previousRenderedRev = lastRenderedRev;
            if (!currentRev.equals(previousRenderedRev)) {
                generation++;
                lastRenderedRev = currentRev;
            }
            lastShownRev = currentRev;
            var head = HEAD_PREFIX + itemUuid + ":" + generation;
            var body = MemoryFormat.format(entries);
            return new ContextInput(head, body);
        }
    }

    @Override
    public String label() {
        return LABEL;
    }

    /** Package-private: the revision last shown to the agent (item render OR tool response). */
    synchronized String lastShownRevision() {
        return lastShownRev;
    }

    /** Package-private: mark the given revision as shown (tool responses also count). */
    synchronized void markRevisionShown(String revision) {
        lastShownRev = revision;
    }
}
