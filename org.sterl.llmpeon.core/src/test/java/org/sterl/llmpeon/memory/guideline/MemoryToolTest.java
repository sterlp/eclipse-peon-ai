package org.sterl.llmpeon.memory.guideline;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.shared.WorkspaceGuideline;
import org.sterl.llmpeon.tool.ToolLoopRequest;
import org.sterl.llmpeon.tool.ToolService;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;

class MemoryToolTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(
            Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC);

    // ---- UC-MEM-1 / R-MEM-1: capacity limit ----

    @Test
    // UC-MEM-1
    void aFullMemoryRejectsAddInsteadOfDroppingTheOldest() {
        var store = new MemoryTestFixtures.InMemoryStore();
        var tool = new MemoryTool(store, FIXED_CLOCK);

        for (int i = 0; i < 200; i++) {
            store.entries.add(new WorkspaceGuideline("entry " + i, "2026-12-01"));
        }
        var before = List.copyOf(store.entries);

        var result = executeToolLoop(tool, store, "memoryAdd",
                "{\"text\": \"entry 201\"}");

        assertThat(store.applyCount.get()).isEqualTo(0);
        assertThat(store.entries).containsExactlyElementsOf(before);
        assertThat(result).contains("200 entry limit reached");
    }

    // ---- UC-MEM-1 / R-MEM-1: valid operations ----

    @Test
    // UC-MEM-1
    void validOperationsUseTrimmedTextDatesAndOneBasedIndices() {
        var store = new MemoryTestFixtures.InMemoryStore();
        var tool = new MemoryTool(store, FIXED_CLOCK);

        store.entries.add(new WorkspaceGuideline("A", "2026-12-01"));
        store.entries.add(new WorkspaceGuideline("B", "2026-12-01"));
        tool.contextItem().render();

        // Add
        executeToolLoop(tool, store, "memoryAdd",
                "{\"text\": \"  trimmed  \"}");
        tool.contextItem().render();
        assertThat(store.applyCount.get()).isEqualTo(1);
        assertThat(store.entries).hasSize(3);
        assertThat(store.entries.get(2).text()).isEqualTo("trimmed");
        assertThat(store.entries.get(2).createdAt()).isEqualTo("2026-12-01");

        // Replace
        executeToolLoop(tool, store, "memoryReplace",
                "{\"index\": 1, \"text\": \"replaced\"}");
        tool.contextItem().render();
        assertThat(store.entries.get(0).text()).isEqualTo("replaced");
        assertThat(store.entries.get(0).createdAt()).isEqualTo("2026-12-01");

        // Remove
        executeToolLoop(tool, store, "memoryRemove",
                "{\"index\": 2}");
        tool.contextItem().render();
        assertThat(store.entries).hasSize(2);

        // Reset
        executeToolLoop(tool, store, "memoryReset", "{}");
        tool.contextItem().render();
        assertThat(store.entries).isEmpty();
    }

    // ---- UC-MEM-1: invalid inputs (parameterisiert) ----

    static Stream<Arguments> invalidInputCases() {
        return Stream.of(
                Arguments.of("memoryAdd", "{\"text\": \"\"}", "blank"),
                Arguments.of("memoryReplace", "{\"index\": 0, \"text\": \"x\"}", "out of range"),
                Arguments.of("memoryReplace", "{\"index\": 5, \"text\": \"x\"}", "out of range"),
                Arguments.of("memoryRemove", "{\"index\": 0}", "out of range"),
                Arguments.of("memoryRemove", "{\"index\": 5}", "out of range"),
                Arguments.of("memoryReplace", "{\"text\": \"x\"}", "index is required"),
                Arguments.of("memoryRemove", "{}", "index is required")
        );
    }

    @ParameterizedTest(name = "{0} {1} → {2}")
    // UC-MEM-1
    @MethodSource("invalidInputCases")
    void invalidInputsLeaveMemoryUnchanged(String toolName, String arguments, String expectedText) {
        var store = new MemoryTestFixtures.InMemoryStore();
        store.entries.add(new WorkspaceGuideline("existing", "2026-12-01"));
        var tool = new MemoryTool(store, FIXED_CLOCK);
        tool.contextItem().render();

        String result = executeToolLoop(tool, store, toolName, arguments);
        assertThat(result).contains(expectedText);
        assertThat(store.applyCount.get()).isEqualTo(0);
    }

    // ---- UC-MEM-2 / R-MEM-3: stale targets (parameterisiert) ----

    static Stream<Arguments> staleOps() {
        return Stream.of(
                Arguments.of("memoryReplace", "{\"index\": 1, \"text\": \"should-fail\"}",
                        List.of("B", "C"), List.of("B", "C")),
                Arguments.of("memoryRemove", "{\"index\": 1}",
                        List.of("B", "C"), List.of("B", "C")),
                Arguments.of("memoryReset", "{}",
                        List.of("B", "C"), List.of("B", "C"))
        );
    }

    @ParameterizedTest(name = "{0} on stale revision")
    // UC-MEM-2
    @MethodSource("staleOps")
    void aStaleIndexNeverHitsTheWrongEntry(String toolName, String arguments,
            List<String> expectedStore, List<String> expectedListed) {
        var store = new MemoryTestFixtures.InMemoryStore();
        var tool = new MemoryTool(store, FIXED_CLOCK);
        store.entries.addAll(List.of(
                new WorkspaceGuideline("A", "2026-12-01"),
                new WorkspaceGuideline("B", "2026-12-01"),
                new WorkspaceGuideline("C", "2026-12-01")));
        tool.contextItem().render();
        store.entries.remove(0); // remove "A" → [B, C]

        var result = executeToolLoop(tool, store, toolName, arguments);
        assertThat(result).contains("has changed since shown");
        // Shows current entries in the correct format (R-MEM-4)
        for (int i = 0; i < expectedListed.size(); i++) {
            assertThat(result).contains((i + 1) + ". [2026-12-01] " + expectedListed.get(i));
        }
        assertThat(result).doesNotContain("pending");
        assertThat(store.applyCount.get()).isEqualTo(0);
        assertThat(store.entries).extracting(WorkspaceGuideline::text)
                .containsExactlyElementsOf(expectedStore);
    }

    @Test
    // UC-MEM-2
    void aStaleReplyBecomesTheNextTargetReference() {
        var store = new MemoryTestFixtures.InMemoryStore();
        var tool = new MemoryTool(store, FIXED_CLOCK);
        store.entries.addAll(List.of(
                new WorkspaceGuideline("A", "2026-12-01"),
                new WorkspaceGuideline("B", "2026-12-01"),
                new WorkspaceGuideline("C", "2026-12-01")));
        tool.contextItem().render();
        store.entries.remove(0); // [B, C]

        // Simulate a stale tool response — the agent sees [B, C] in the response
        // and that response becomes the next target reference (BUG 5 fix)
        // Use the tool to trigger a stale response which marks the fresh revision
        executeToolLoop(tool, store, "memoryReplace",
                "{\"index\": 2, \"text\": \"should-fail-stale\"}");

        // The stale response updated lastShownRev to [B, C]
        // Now the agent uses that reference: replace entry 2 ("C") → "C-replaced"
        executeToolLoop(tool, store, "memoryReplace",
                "{\"index\": 2, \"text\": \"C-replaced\"}");

        assertThat(store.entries).extracting(WorkspaceGuideline::text)
                .containsExactly("B", "C-replaced");
    }

    // ---- UC-MEM-1: multi-op round (add + replace + remove) ----

    @Test
    // UC-MEM-1
    void addReplaceRemoveInOneRoundAffectsAllSlots() {
        var store = new MemoryTestFixtures.InMemoryStore();
        var tool = new MemoryTool(store, FIXED_CLOCK);
        store.entries.addAll(List.of(
                new WorkspaceGuideline("A", "2026-12-01"),
                new WorkspaceGuideline("B", "2026-12-01"),
                new WorkspaceGuideline("C", "2026-12-01")));
        tool.contextItem().render();

        var service = new ToolService(false);
        service.addTool(tool);

        var round = new AtomicInteger();
        var model = MemoryTestFixtures.asModel(req -> {
            if (round.incrementAndGet() == 1) {
                return ChatResponse.builder().aiMessage(AiMessage.builder()
                        .toolExecutionRequests(List.of(
                                ToolExecutionRequest.builder().id("1").name("memoryAdd")
                                        .arguments("{\"text\": \"D\"}").build(),
                                ToolExecutionRequest.builder().id("2").name("memoryReplace")
                                        .arguments("{\"index\": 1, \"text\": \"A2\"}").build(),
                                ToolExecutionRequest.builder().id("3").name("memoryRemove")
                                        .arguments("{\"index\": 3}").build()))
                        .build()).build();
            }
            return ChatResponse.builder().aiMessage(AiMessage.from("done")).build();
        });

        var memory = new ThreadSafeMemory();
        memory.add(UserMessage.from("go"));
        var req = ToolLoopRequest.builder()
                .memory(memory)
                .chatModel(new ConfiguredChatModel(LlmConfig.newOpenAi("mock"), model))
                .build();
        service.executeLoop(req);

        assertThat(store.applyCount.get()).isEqualTo(1);
        assertThat(store.entries).extracting(WorkspaceGuideline::text)
                .containsExactly("A2", "B", "D");
    }

    // ---- BUG 6: Lesefehler ----

    @Test
    // UC-MEM-1
    void readFailurePreventsToolOperationAndNeverApplies() {
        var store = new MemoryTestFixtures.InMemoryStore();
        store.failRead = true;
        var tool = new MemoryTool(store, FIXED_CLOCK);

        // The tool throws RuntimeException via SmartToolExecutor which runAllTools catches as non-cancel.
        // The loop retries the model, gets "done", and the error appears in the result.
        executeToolLoopThrowing(tool, store, "memoryAdd", "{\"text\": \"irrelevant\"}");
        // Because the tool threw before any pending change was registered, no apply happens.
        assertThat(store.applyCount.get()).isEqualTo(0);
    }

    // ---- helpers ----

    private static String executeToolLoop(
            MemoryTool tool, MemoryTestFixtures.InMemoryStore store,
            String toolName, String arguments) {

        var service = new ToolService(false);
        service.addTool(tool);

        var round = new AtomicInteger();
        var model = MemoryTestFixtures.asModel(req -> {
            if (round.incrementAndGet() == 1) {
                return ChatResponse.builder().aiMessage(AiMessage.builder()
                        .toolExecutionRequests(List.of(ToolExecutionRequest.builder()
                                .id("1").name(toolName).arguments(arguments).build()))
                        .build()).build();
            }
            return ChatResponse.builder().aiMessage(AiMessage.from("done")).build();
        });

        var memory = new ThreadSafeMemory();
        memory.add(UserMessage.from("go"));
        var req = ToolLoopRequest.builder()
                .memory(memory)
                .chatModel(new ConfiguredChatModel(LlmConfig.newOpenAi("mock"), model))
                .build();
        service.executeLoop(req);

        return memory.getCopy().stream()
                .filter(m -> m instanceof ToolExecutionResultMessage)
                .map(m -> ((ToolExecutionResultMessage) m).text())
                .reduce((first, second) -> second)
                .orElse("");
    }

    /** Like executeToolLoop but propagates RuntimeException from tool failures. */
    private static void executeToolLoopThrowing(
            MemoryTool tool, MemoryTestFixtures.InMemoryStore store,
            String toolName, String arguments) {

        var service = new ToolService(false);
        service.addTool(tool);

        var round = new AtomicInteger();
        var model = MemoryTestFixtures.asModel(req -> {
            if (round.incrementAndGet() == 1) {
                return ChatResponse.builder().aiMessage(AiMessage.builder()
                        .toolExecutionRequests(List.of(ToolExecutionRequest.builder()
                                .id("1").name(toolName).arguments(arguments).build()))
                        .build()).build();
            }
            return ChatResponse.builder().aiMessage(AiMessage.from("done")).build();
        });

        var memory = new ThreadSafeMemory();
        memory.add(UserMessage.from("go"));
        var req = ToolLoopRequest.builder()
                .memory(memory)
                .chatModel(new ConfiguredChatModel(LlmConfig.newOpenAi("mock"), model))
                .build();
        service.executeLoop(req);
    }
}
