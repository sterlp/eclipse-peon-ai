package org.sterl.llmpeon.memory.guideline;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.sterl.llmpeon.agent.AiDevAgent;
import org.sterl.llmpeon.agent.UserMessageBuilder;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.shared.WorkspaceGuideline;
import org.sterl.llmpeon.tool.ToolService;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;

class MemoryContextItemTest {

    // ---- UC-MEM-3 / R-MEM-4: change-back is re-sent via real UserMessageBuilder ----

    @Test
    // UC-MEM-3
    @Timeout(60)
    void aChangeBackIsSentAgain() {
        var store = new MemoryTestFixtures.InMemoryStore();
        var item = new MemoryContextItem(store);

        // State A → inject into real history via UserMessageBuilder
        store.entries.add(new WorkspaceGuideline("A", "2026-12-01"));
        var memory = new ThreadSafeMemory();
        var builder = new UserMessageBuilder();
        var aBlock = item.render();
        assertThat(aBlock).isNotNull();
        assertThat(aBlock.body()).contains("A");
        memory.add(UserMessage.from(aBlock.toString()));

        // State B → sent because it differs
        store.entries.add(new WorkspaceGuideline("B", "2026-12-01"));
        var inputsB = builder.contextInputs(memory, () -> List.of(item), m -> {});
        assertThat(inputsB).isNotEmpty();
        assertThat(inputsB.get(0).body()).contains("A").contains("B");
        memory.add(UserMessage.from(inputsB.get(0).toString()));

        // Back to A → sent again because generation differs from last A block
        store.entries.clear();
        store.entries.add(new WorkspaceGuideline("A", "2026-12-01"));
        var inputsA2 = builder.contextInputs(memory, () -> List.of(item), m -> {});
        assertThat(inputsA2).isNotEmpty();
        assertThat(inputsA2.get(0).body()).contains("A").doesNotContain("B");
        assertThat(inputsA2.get(0).head()).isNotEqualTo(aBlock.head());
    }

    // ---- UC-MEM-3 / R-MEM-4: unchanged content is not re-sent ----

    @Test
    // UC-MEM-3
    @Timeout(60)
    void unchangedAndUnobservedChangesAreNotSentAgain() {
        var store = new MemoryTestFixtures.InMemoryStore();
        store.entries.add(new WorkspaceGuideline("A", "2026-12-01"));

        var item = new MemoryContextItem(store);
        var builder = new UserMessageBuilder();
        var memory = new ThreadSafeMemory();

        // render A → inject into history
        var aBlock = item.render();
        memory.add(UserMessage.from(aBlock.toString()));

        // Change store to B (unobserved — no render)
        store.entries.add(new WorkspaceGuideline("B", "2026-12-01"));

        // Change store back to A (unobserved — no render)
        store.entries.clear();
        store.entries.add(new WorkspaceGuideline("A", "2026-12-01"));

        // contextInputs must return empty: A is already in history
        var inputs = builder.contextInputs(memory, () -> List.of(item), m -> {});
        assertThat(inputs).isEmpty();

        // A second, independent item with separate history DOES see its first render
        var item2 = new MemoryContextItem(store);
        var memory2 = new ThreadSafeMemory();
        var inputs2 = builder.contextInputs(memory2, () -> List.of(item2), m -> {});
        assertThat(inputs2).isNotEmpty();
        assertThat(inputs2.get(0).body()).contains("A");
    }

    // ---- UC-MEM-3 / R-MEM-4: empty memory is sent and restored after compact ----

    @Test
    // UC-MEM-3
    @Timeout(60)
    void emptyMemoryIsSentAndRestoredAfterCompact() {
        var store = new MemoryTestFixtures.InMemoryStore();
        var item = new MemoryContextItem(store);

        // Add initial content → render so the agent has context
        store.entries.add(new WorkspaceGuideline("X", "2026-12-01"));
        var withX = item.render();
        assertThat(withX.body()).contains("X");

        // Build agent with context
        var config = LlmConfig.builder().model("mock").build();
        var mockModel = MemoryTestFixtures.asModel(req ->
                ChatResponse.builder().aiMessage(AiMessage.from("compacted summary")).build());
        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        agent.setTurnContextSupplier(() -> List.of(item));
        agent.addMessage(UserMessage.from("old message"));
        agent.addMessage(AiMessage.from("AI response"));
        agent.addMessage(UserMessage.from("one more")); // R16 guard: min 3 messages

        // Clear store BEFORE compact so the context block during compact is "No memory entries."
        store.entries.clear();

        // Compact
        agent.compact(m -> {}, null);

        // After compact, getMemory() contains "No memory entries." block
        var memory = agent.getMemory();
        var allTexts = memory.getCopy().stream()
                .filter(m -> m instanceof UserMessage)
                .map(Object::toString)
                .toList();
        assertThat(allTexts.stream().anyMatch(t -> t.contains("No memory entries."))).isTrue();

        // An unchanged follow-up turn must NOT add the empty block again
        var builder = new UserMessageBuilder();
        var inputs = builder.contextInputs(memory, () -> List.of(item), m -> {});
        assertThat(inputs).isEmpty();
    }

    // ---- BUG 6: Lesefehler im render() liefert keinen Block ----

    @Test
    // UC-MEM-3
    void renderReturnsNullOnReadFailure() {
        var store = new MemoryTestFixtures.InMemoryStore();
        store.failRead = true;
        var item = new MemoryContextItem(store);

        var result = item.render();
        assertThat(result).isNull();
    }

    @Test
    // UC-MEM-3
    void secondItemSeesSameDataIndependently() {
        var store = new MemoryTestFixtures.InMemoryStore();
        store.entries.add(new WorkspaceGuideline("shared", "2026-12-01"));

        var item1 = new MemoryContextItem(store);
        var item2 = new MemoryContextItem(store);

        var r1 = item1.render();
        var r2 = item2.render();

        assertThat(r1.body()).isEqualTo(r2.body());
        // Different UUIDs in heads
        assertThat(r1.head()).isNotEqualTo(r2.head());
    }
}
