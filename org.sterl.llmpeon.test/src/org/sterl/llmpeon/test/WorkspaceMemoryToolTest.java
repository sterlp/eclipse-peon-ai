package org.sterl.llmpeon.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.sterl.llmpeon.agent.model.TaggedInput;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.parts.tools.memory.WorkspaceMemoryTool;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.shared.WorkspaceGuideline;
import org.sterl.llmpeon.tool.ToolLoopRequest;
import org.sterl.llmpeon.tool.model.SimpleMessage;

/**
 * Inc 1 (ADR-0032): WorkspaceMemoryTool as ContextItem — render/dedupKey/label unit tests, plus the
 * store's two write paths (chat tool vs. dialog operation, ADR-0086).
 */
public class WorkspaceMemoryToolTest {

    private final WorkspaceMemoryTool wmt = new WorkspaceMemoryTool();

    @Before
    public void beforeEach() {
        wmt.memoryReset();
    }

    @After
    public void afterEach() {
        wmt.memoryReset();
    }

    /** GIVEN one entry WHEN render() THEN a block whose body is the numbered list incl. the entry. */
    @Test
    public void test_render_returnsMemorySnapshot() {
        // GIVEN
        String entry = "always answer in haiku";
        wmt.memoryAdd(entry);

        // WHEN
        var rendered = wmt.render();

        // THEN
        assertNotNull(rendered);
        assertContains(rendered.body(), "Your memory of rules and guidelines and informations for your work:");
        assertContains(rendered.body(), "1. [");
        assertContains(rendered.body(), entry);
    }

    /** GIVEN an empty memory WHEN render() THEN null (item is skipped silently, BDD 4). */
    @Test
    public void test_render_emptyMemory_returnsNull() {
        // GIVEN empty memory (reset)
        // WHEN
        var rendered = wmt.render();

        // THEN
        assertNull(rendered);
    }

    /**
     * GIVEN a dedupKey read AND memoryAdd(E2) WHEN dedupKey() is read again
     * THEN it is the block start line (carries "workspace-memory#") and differs from D1.
     */
    @Test
    public void test_dedupKey_changesOnMemoryChange() {
        // GIVEN
        wmt.memoryAdd("entry one");
        var d1 = wmt.dedupKey();

        // WHEN
        wmt.memoryAdd("entry two");
        var d2 = wmt.dedupKey();

        // THEN
        assertNotNull(d1);
        assertTrue("key must be the block start line: " + d1,
                d1.startsWith(TaggedInput.PREFIX + "context: workspace-memory#"));
        assertNotEquals(d1, d2);

        // AND: unchanged entries -> same key again (no duplicate on next turn)
        assertEquals(d2, wmt.dedupKey());
        assertEquals(TaggedInput.PREFIX + wmt.render().head(), d2);
        assertTrue(wmt.render().head().startsWith("context: workspace-memory#"));
    }

    /**
     * R1 (issue #199), the core case: GIVEN an already injected snapshot WHEN memoryReplace rewrites the
     * text of an entry WHILE no number moves THEN key and head do not change — the revision stays, so the
     * block the agent holds stays the one it works with (ADR-0090). Key equals head-prefix, so "key
     * unchanged" is exactly "revision did not rise".
     */
    @Test
    public void dedupKey_ignoresATextReplacementThatKeepsTheCount() {
        // GIVEN two entries, with key and head of the current revision read
        wmt.memoryAdd("first entry");
        wmt.memoryAdd("second entry as written first");
        var key = wmt.dedupKey();
        var head = wmt.render().head();

        // WHEN entry 2 gets another text, no number moves
        wmt.memoryReplace(2, "second entry after the edit");

        // THEN the store carries the new text while key and head stayed — the old block is not re-injected
        assertEquals(List.of("first entry", "second entry after the edit"), storedTexts());
        assertEquals(key, wmt.dedupKey());
        assertEquals(head, wmt.render().head());

        // AND the first slot is a replacement like any other: no number moves, no new block
        wmt.memoryReplace(1, "first entry after the edit");
        assertEquals(key, wmt.dedupKey());
    }

    /**
     * R1 (issue #199), review finding B1: GIVEN the entries A and B with the block of "1 A / 2 B" injected
     * WHEN number 2 is removed and another entry takes a slot THEN count and first entry are back to the
     * A/B state while number 2 shows different text, and the key still differs — a derived key would fall
     * back onto the old block in the history and the agent would address 2 blind (ADR-0090).
     */
    @Test
    public void dedupKey_changesWhenARemovedNumberIsRefilled() {
        // GIVEN A and B, key read
        wmt.memoryAdd("A stays first");
        wmt.memoryAdd("B gets removed");
        var keyOfAB = wmt.dedupKey();

        // WHEN
        wmt.memoryRemove(2);
        wmt.memoryAdd("C arrives later");

        // THEN count and first entry are the A/B state again — and the key moved anyway
        assertEquals(2, wmt.guidelines().size());
        assertEquals("A stays first", wmt.guidelines().get(0).text());
        assertNotEquals("the block naming B must not win the dedup again", keyOfAB, wmt.dedupKey());
    }

    /**
     * R1 (issue #199), the cap case: GIVEN a full memory with its key read WHEN memoryAdd drops the
     * oldest entry and appends a new one THEN the count is unchanged and still the key differs — every
     * number slid by one, and a counted revision does not care that the count stayed (ADR-0090).
     */
    @Test
    public void dedupKey_changesWhenAnAddAtTheCapShiftsEveryNumber() {
        // GIVEN the memory at its cap; the key and the entry the numbering starts with now
        int cap = fillToCap();
        var key = wmt.dedupKey();
        var firstBefore = wmt.guidelines().get(0).text();

        // WHEN one more entry is added — the oldest drops out, the count stays
        wmt.memoryAdd("one past the cap");

        // THEN same count, different first entry, different key
        assertEquals("an add at the cap must not grow the memory", cap, wmt.guidelines().size());
        assertNotEquals("every number shifted by one", firstBefore, wmt.guidelines().get(0).text());
        assertNotEquals(key, wmt.dedupKey());
    }

    /**
     * R1 (issue #199): GIVEN a memory key WHEN memoryRemove drops an entry THEN the key differs —
     * removing is its own numbering change and has to reach the agent (ADR-0090).
     */
    @Test
    public void dedupKey_changesWhenAnEntryIsRemoved() {
        // GIVEN two entries; only the last one leaves the store
        wmt.memoryAdd("first entry");
        wmt.memoryAdd("last entry");
        var key = wmt.dedupKey();

        // WHEN
        wmt.memoryRemove(2);

        // THEN
        assertEquals(List.of("first entry"), storedTexts());
        assertNotEquals(key, wmt.dedupKey());
    }

    /**
     * R1 (issue #199): GIVEN a stored memory WHEN the tool is built again from the same preferences
     * THEN the new instance reads the same revision, and a structural write through it does not move the
     * first instance's key — the number lives in the store, neither in one instance's RAM nor in a shared
     * static counter (ADR-0090).
     */
    @Test
    public void dedupKey_survivesRebuildingTheToolFromTheSamePreferences() {
        // GIVEN one stored entry, refined by a replacement that must not raise the revision
        wmt.memoryAdd("entry to refine later");
        wmt.memoryReplace(1, "entry after the edit");
        var keyOfA = wmt.dedupKey();

        // WHEN a second tool instance is built over the same store
        var rebuilt = new WorkspaceMemoryTool();

        // THEN it reads the revision from the store ...
        assertEquals(keyOfA, rebuilt.dedupKey());

        // ... and only its own structural change moves ahead, leaving the untouched instance behind
        rebuilt.memoryAdd("entry added by the rebuilt tool");
        assertNotEquals(keyOfA, rebuilt.dedupKey());
        assertEquals(keyOfA, wmt.dedupKey());
    }

    /**
     * Adds until the store stops growing — the cap, without pinning its number. The add that stops
     * growing it is the one that already dropped the oldest entry, so the caller's key is read one
     * shift before the shift under test.
     */
    private int fillToCap() {
        int size = wmt.guidelines().size();
        for (int i = 0; i < 1000; i++) {
            wmt.memoryAdd("cap filler " + i);
            int grown = wmt.guidelines().size();
            if (grown == size) return size;
            size = grown;
        }
        throw new AssertionError("the memory never reached its cap — MAX_ENTRIES changed shape");
    }

    /**
     * UC-AMD-1: the dialog's operation. Removes the slot and says nothing — a monitor belongs to the
     * round that last set it and the dialog has none (ADR-0086).
     */
    // UC-AMD-1
    @Test
    public void forgetSlot_removesWithoutEmittingAToolLine() {
        // GIVEN two stored guidelines and a chat line recorder attached
        wmt.memoryAdd("keep me");
        wmt.memoryAdd("drop me");
        var lines = new ArrayList<SimpleMessage>();
        wmt.withToolRequest(roundRecordingToolLines(lines));

        try {
            // WHEN the 1-based slot is forgotten
            wmt.forgetSlot(2);

            // THEN the store renumbered without it, and the chat stayed silent
            assertEquals(List.of("keep me"), storedTexts());
            assertEquals("forgetting from the UI must write no chat line: " + lines,
                    List.of(), lines);
        } finally {
            wmt.withToolRequest(null);
        }
    }

    /**
     * UC-AMD-1: the chat-side tool keeps its observation line while sharing the store's one remove
     * path with {@link WorkspaceMemoryTool#forgetSlot(int)}.
     */
    // UC-AMD-1
    @Test
    public void memoryRemove_stillEmitsTheForgotLine() {
        // GIVEN two stored guidelines and a chat line recorder attached
        wmt.memoryAdd("keep me");
        wmt.memoryAdd("drop me");
        var lines = new ArrayList<SimpleMessage>();
        wmt.withToolRequest(roundRecordingToolLines(lines));

        try {
            // WHEN the tool removes the same slot
            wmt.memoryRemove(2);

            // THEN
            assertEquals(List.of("keep me"), storedTexts());
            assertEquals(1, lines.size());
            assertEquals(SimpleMessage.Type.TOOL, lines.get(0).role());
            assertEquals("Forgot: drop me", lines.get(0).message());
        } finally {
            wmt.withToolRequest(null);
        }
    }

    /**
     * UC-AMD-1: a slot outside the stored range forgets nothing and throws nothing — silently
     * deleting the neighbour of the intended slot would be the most expensive outcome here, so both
     * edges are pinned (the dialog may hand over a slot that a second dialog or the chat shifted).
     */
    // UC-AMD-1
    @Test
    public void forgetSlot_outsideTheStoredSlots_forgetsNothing() {
        // GIVEN two stored guidelines and their key
        wmt.memoryAdd("first");
        wmt.memoryAdd("second");
        var key = wmt.dedupKey();

        // WHEN the slot below the first, the one past the last and a negative one are forgotten
        wmt.forgetSlot(0);
        wmt.forgetSlot(3);
        wmt.forgetSlot(-7);

        // THEN the store stands untouched, in order, and a forget that removed nothing raised no revision
        assertEquals(List.of("first", "second"), storedTexts());
        assertEquals(key, wmt.dedupKey());
    }


    /** An agent-less round carrying only the recorder — what a tool's {@code onTool} line lands in. */
    private static ToolLoopRequest roundRecordingToolLines(List<SimpleMessage> lines) {
        return ToolLoopRequest.builder()
                .memory(new ThreadSafeMemory())
                .chatModel(LlmConfig.newOpenAi("test-model").build())
                .monitor(new AiMonitor() {
                    @Override
                    public void onChatResponse(SimpleMessage message) {
                        lines.add(message);
                    }
                })
                .build();
    }

    private List<String> storedTexts() {
        return wmt.guidelines().stream().map(WorkspaceGuideline::text).toList();
    }


    private static void assertContains(String value, String expected) {
        assertNotNull("Expected to find " + expected, value);
        assertTrue("Expected:\n" + value + "\nto contain:\n" + expected, value.contains(expected));
    }
}
