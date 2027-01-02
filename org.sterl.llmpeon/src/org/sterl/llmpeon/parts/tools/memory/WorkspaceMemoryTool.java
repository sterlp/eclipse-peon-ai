package org.sterl.llmpeon.parts.tools.memory;

import static org.sterl.llmpeon.parts.PeonConstants.PLUGIN_ID;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.jspecify.annotations.Nullable;
import org.osgi.service.prefs.BackingStoreException;
import org.sterl.llmpeon.agent.model.ContextInput;
import org.sterl.llmpeon.agent.model.TaggedInput;
import org.sterl.llmpeon.context.ContextItem;
import org.sterl.llmpeon.parts.tools.AbstractEclipseTool;
import org.sterl.llmpeon.shared.ArgsUtil;
import org.sterl.llmpeon.shared.WorkspaceGuideline;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

public class WorkspaceMemoryTool extends AbstractEclipseTool implements ContextItem {

    private static final ILog LOG = Platform.getLog(WorkspaceMemoryTool.class);

    private static final String PREF_KEY = "workspaceGuidelineMemory";
    /** Numbering revision, kept next to the entries and never derived from them (ADR-0090). */
    private static final String REVISION_KEY = "workspaceGuidelineRevision";
    private static final int MAX_ENTRIES = 200;

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<List<WorkspaceGuideline>> LIST_TYPE = new TypeReference<>() {};

    private final IEclipsePreferences prefs = InstanceScope.INSTANCE.getNode(PLUGIN_ID);

    private final CopyOnWriteArrayList<WorkspaceGuideline> entries = new CopyOnWriteArrayList<>();

    /**
     * Counts every change that can move a number. Read outside the write monitor (turn context runs on
     * job threads, the dialog on the UI thread), hence volatile; absent in the store = start of the
     * numbering, nothing is migrated (ADR-0090, org.sterl.llmpeon.core/docs/context-architecture.md R1).
     */
    private volatile long revision;

    public WorkspaceMemoryTool() {
        load();
    }

    // ---------------------------------------------------------------------
    // Tools for the LLM
    // ---------------------------------------------------------------------

    @Tool("Store a durable fact, preference, self-correction, or operational constraint (e.g. agent permissions/limits) — kept ALWAYS across all projects and agents for this user, never shared outside their context. Use this proactively whenever you learn something worth remembering long-term.\n" +
          "Project-only rules meant for any developer go in that project's AGENTS.md instead.\n" +
          "There are " + MAX_ENTRIES + " slots; if full, merge/update the closest existing entry instead of skipping the write.")
    public void memoryAdd(
            @P(name = "text", description = "One short brief important rule, preference, or fact.") String text) {
        ArgsUtil.requireNonBlank(text, "text");

        var trimmed = text.trim();
        if (trimmed.isEmpty())
            return;

        synchronized (this) {
            if (entries.size() >= MAX_ENTRIES && !entries.isEmpty()) {
                entries.remove(0);
            }
            String date = LocalDate.now().toString();
            entries.add(new WorkspaceGuideline(trimmed, date));
            saveStructure();
        }
        onTool("Memorizing: " + text);
    }

    @Tool("Remove a guideline by its number as shown in the Memory block.")
    public void memoryRemove(@P(name = "index", description = "1-based index from the Memory block.") Integer index) {

        ArgsUtil.requireNonNull(index, "index");

        var forgot = removeAt(index - 1);
        if (forgot != null) {
            onTool("Forgot: " + forgot.text());
        }
    }

    @Tool("Replace a guideline by its 1-based index. Refine stored facts without losing the slot.")
    public void memoryReplace(@P(name = "index", description = "1-based index from the Memory block.") Integer index,
            @P(name = "text", description = "New short sentence for this guideline.") String text) {

        ArgsUtil.requireNonNull(index, "index");
        ArgsUtil.requireNonBlank(text, "text");

        int listIndex = index - 1;
        if (text == null || text.isBlank())
            return;

        synchronized (this) {
            if (listIndex < 0 || listIndex >= entries.size())
                return;
            WorkspaceGuideline old = entries.get(listIndex);
            entries.set(listIndex, new WorkspaceGuideline(text.trim(), old.createdAt()));
            // no saveStructure(): no number moved, so the injected block stays the one to work with
            saveEntries();
        }
        onTool("Memorizing: " + text);
    }

    @Tool("Clear all workspace guidelines. Use only if the user explicitly asks to reset memory.")
    public void memoryReset() {
        synchronized (this) {
            entries.clear();
            saveStructure();
        }
        onTool("Memory cleared");
    }

    // ---------------------------------------------------------------------
    // Read and forget for the UI (Agent Memory button)
    // ---------------------------------------------------------------------

    /**
     * Snapshot of the stored guidelines — the same numbered list the agents see in the Memory block.
     * The Agent Memory dialog reads through this and writes through {@link #forgetSlot(int)}: the
     * store stays the only owner of the guidelines (ADR-0086,
     * docs/adr/0086-ui-schreibt-ueber-die-ablage-nie-ueber-ein-agenten-werkzeug.md).
     */
    public List<WorkspaceGuideline> guidelines() {
        return snapshot();
    }

    /**
     * Forget the guideline at the 1-based slot the dialog shows. Writes no chat line on purpose: a
     * monitor belongs to the round that last set it and a dialog has none (ADR-0086,
     * docs/adr/0086-ui-schreibt-ueber-die-ablage-nie-ueber-ein-agenten-werkzeug.md). An out-of-range
     * slot removes nothing — another dialog or a chat-side change may have shifted the numbering.
     */
    public void forgetSlot(int slot) {
        removeAt(slot - 1);
    }

    /** The one place a guideline leaves the store by slot; answers null if the slot was not there. */
    private @Nullable WorkspaceGuideline removeAt(int listIndex) {
        synchronized (this) {
            if (listIndex < 0 || listIndex >= entries.size())
                return null;
            var removed = entries.remove(listIndex);
            saveStructure();
            return removed;
        }
    }

    // ---------------------------------------------------------------------
    // Storage helpers (Jackson)
    // ---------------------------------------------------------------------

    private void load() {
        revision = prefs.getLong(REVISION_KEY, 0);
        String json = prefs.get(PREF_KEY, null);
        if (json == null || json.isBlank()) {
            return;
        }
        try {
            List<WorkspaceGuideline> list = MAPPER.readValue(json, LIST_TYPE);
            entries.clear();
            entries.addAll(list);
        } catch (Exception e) {
            LOG.error("Could not parse stored workspace guidelines (" + PREF_KEY + ") — memory starts empty", e);
            entries.clear();
        }
    }

    /**
     * The one seam of every change that can move a number — {@code memoryAdd}, {@link #removeAt(int)}
     * (tool and dialog) and {@code memoryReset}. The revision goes to the store BEFORE the entries: a
     * failing second write costs one block too many, the reverse order would withhold one (ADR-0090).
     */
    private void saveStructure() {
        var next = revision + 1;
        try {
            prefs.putLong(REVISION_KEY, next);
            prefs.flush();
        } catch (BackingStoreException e) {
            throw new RuntimeException(e);
        }
        revision = next;
        saveEntries();
    }

    private void saveEntries() {
        try {
            String json = MAPPER.writeValueAsString(entries);
            prefs.put(PREF_KEY, json);
            prefs.flush();
        } catch (BackingStoreException | RuntimeException e) {
            throw new RuntimeException(e);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /** The one read of the store per call — key, head and body have to come from the same state. */
    private List<WorkspaceGuideline> snapshot() {
        return List.copyOf(entries);
    }

    /**
     * Counted revision, carried by {@link #dedupKey()} and the head of {@link #render()} as one string —
     * the dedup check matches the key against the start line of the injected block. Counted, never
     * derived: a count plus an entry fingerprint collides after remove-then-add (ADR-0090,
     * org.sterl.llmpeon.core/docs/context-architecture.md R1).
     */
    private static String blockName(long revision) {
        return "workspace-memory#" + revision;
    }

    @Override
    public String dedupKey() {
        if (snapshot().isEmpty()) return null;
        return TaggedInput.PREFIX + ContextInput.headFor(blockName(revision));
    }

    @Override
    public String label() {
        return "Agent Memory";
    }

    @Override
    public ContextInput render() {
        var current = snapshot();
        if (current.isEmpty()) return null;
        var name = blockName(revision);
        var ls = System.lineSeparator();

        StringBuilder sb = new StringBuilder();
        sb.append("Your memory of rules and guidelines and informations for your work:").append(ls).append(ls);

        for (int i = 0; i < current.size(); i++) {
            sb.append(entryLine(i + 1, current.get(i))).append(ls);
        }

        return new ContextInput(name, sb.toString().trim());
    }

    /**
     * The numbered "i. [date] " prefix of the memory block, 1-based.
     */
    private static String linePrefix(int index, WorkspaceGuideline g) {
        return index + ". [" + g.createdAt() + "] ";
    }

    /**
     * The numbered "i. [date] text" line of the memory block, 1-based.
     */
    private static String entryLine(int index, WorkspaceGuideline g) {
        return linePrefix(index, g) + g.text();
    }
}
