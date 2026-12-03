package org.sterl.llmpeon.memory.guideline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.shared.WorkspaceGuideline;
import org.sterl.llmpeon.tool.ToolLoopRequest;
import org.sterl.llmpeon.tool.ToolService;
import org.sterl.llmpeon.tool.tools.DiskFileReadTool;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.response.ChatResponse;

class MemoryToolRoundTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(
            Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC);

    // ---- UC-MEM-2: own change is not stale next round ----

    @Test
    // UC-MEM-2
    @Timeout(60)
    void ownChangeIsNotStaleNextRound() {
        var store = new MemoryTestFixtures.InMemoryStore();
        store.entries.add(new WorkspaceGuideline("A", "2026-12-01"));
        store.entries.add(new WorkspaceGuideline("B", "2026-12-01"));
        store.entries.add(new WorkspaceGuideline("C", "2026-12-01"));

        var tool = new MemoryTool(store, FIXED_CLOCK);
        tool.contextItem().render();

        var service = new ToolService(false);
        service.addTool(tool);

        // Round 1: add "D"
        // Round 2: remove index 4 ("D") — must succeed because own change was marked shown
        var round = new AtomicInteger();
        var model = MemoryTestFixtures.asModel(req -> {
            int r = round.incrementAndGet();
            if (r == 1) {
                return ChatResponse.builder().aiMessage(AiMessage.builder()
                        .toolExecutionRequests(List.of(
                                ToolExecutionRequest.builder().id("add1").name("memoryAdd")
                                        .arguments("{\"text\": \"D\"}").build()))
                        .build()).build();
            }
            if (r == 2) {
                return ChatResponse.builder().aiMessage(AiMessage.builder()
                        .toolExecutionRequests(List.of(
                                ToolExecutionRequest.builder().id("rm1").name("memoryRemove")
                                        .arguments("{\"index\": 4}").build()))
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

        assertThat(store.entries).hasSize(3);
        assertThat(store.entries.get(0).text()).isEqualTo("A");
        assertThat(store.entries.get(1).text()).isEqualTo("B");
        assertThat(store.entries.get(2).text()).isEqualTo("C");
    }

    // ---- UC-MEM-4 S1 / R-MEM-2/5: two adds in one round with intermediate tool ----

    @Test
    // UC-MEM-4
    @Timeout(60)
    void twoAddsInOneRoundAreStoredOnce() throws IOException {
        var tempDir = Files.createTempDirectory("mem-test-");
        try {
            var tempFile = tempDir.resolve("test.txt");
            Files.writeString(tempFile, "hello");

            var store = new MemoryTestFixtures.InMemoryStore();
            store.statusText = "saved";
            var tool = new MemoryTool(store, FIXED_CLOCK);
            var readTool = new DiskFileReadTool(tempDir);

            var service = new ToolService(false);
            service.addTool(tool);
            service.addTool(readTool);

            // Round 1: memoryAdd "first", diskReadFile, memoryAdd "second" in ONE response
            // Round 2: done — to inspect results
            var round = new AtomicInteger();
            var model = MemoryTestFixtures.asModel(req -> {
                int r = round.incrementAndGet();
                if (r == 1) {
                    return ChatResponse.builder().aiMessage(AiMessage.builder()
                            .toolExecutionRequests(List.of(
                                    ToolExecutionRequest.builder().id("add1").name("memoryAdd")
                                            .arguments("{\"text\": \"first\"}").build(),
                                    ToolExecutionRequest.builder().id("read1").name("diskReadFile")
                                            .arguments("{\"filePath\": \"" + tempFile + "\"}").build(),
                                    ToolExecutionRequest.builder().id("add2").name("memoryAdd")
                                            .arguments("{\"text\": \"second\"}").build()))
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

            // Apply happened once for the entire round
            assertThat(store.applyCount.get()).isEqualTo(1);
            assertThat(store.entries).hasSize(2);
            assertThat(store.entries.get(0).text()).isEqualTo("first");
            assertThat(store.entries.get(1).text()).isEqualTo("second");

            // Per-call-ID oracles: status only on add2 result, not add1 or read
            var results = memory.getCopy().stream()
                    .filter(m -> m instanceof ToolExecutionResultMessage)
                    .map(m -> (ToolExecutionResultMessage) m)
                    .toList();

            var add1Result = findByToolCallId(results, "add1");
            var readResult = findByToolCallId(results, "read1");
            var add2Result = findByToolCallId(results, "add2");

            assertThat(add1Result).isNotNull();
            assertThat(readResult).isNotNull();
            assertThat(add2Result).isNotNull();

            // add1: preview shows only "first", no status, no "second"
            assertThat(add1Result.text()).contains("first");
            assertThat(add1Result.text()).doesNotContain("second");
            assertThat(add1Result.text()).doesNotContain("saved");

            // read: file content, no memory status
            assertThat(readResult.text()).contains("hello");
            assertThat(readResult.text()).doesNotContain("first");
            assertThat(readResult.text()).doesNotContain("saved");

            // add2: preview shows both + pending, then completion suffix with final state + status
            assertThat(add2Result.text()).contains("first");
            assertThat(add2Result.text()).contains("second");
            assertThat(add2Result.text()).contains("saved");
        } finally {
            try { Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(p -> { try { Files.delete(p); } catch (IOException ignored) {} }); } catch (IOException ignored) {}
        }
    }

    // ---- UC-MEM-4 S2 / R-MEM-5: cancel in SAME round still applies pending memory ----

    @Test
    // UC-MEM-4
    @Timeout(60)
    void aLaterToolCancellationStillAppliesPendingMemory() {
        var store = new MemoryTestFixtures.InMemoryStore();
        var tool = new MemoryTool(store, FIXED_CLOCK);

        var cancelEntered = new AtomicInteger();

        var service = new ToolService(false);
        service.addTool(tool);
        service.addTool(new CancelTool(() -> cancelEntered.incrementAndGet()));

        // Model: memoryAdd AND cancel in ONE response (same round)
        var model = MemoryTestFixtures.asModel(req -> {
            return ChatResponse.builder().aiMessage(AiMessage.builder()
                    .toolExecutionRequests(List.of(
                            ToolExecutionRequest.builder().id("add1").name("memoryAdd")
                                    .arguments("{\"text\": \"before cancel\"}").build(),
                            ToolExecutionRequest.builder().id("cancel1").name("cancel")
                                    .arguments("{}").build()))
                    .build()).build();
        });

        var memory = new ThreadSafeMemory();
        memory.add(UserMessage.from("go"));
        var req = ToolLoopRequest.builder()
                .memory(memory)
                .chatModel(new ConfiguredChatModel(LlmConfig.newOpenAi("mock"), model))
                .build();

        assertThatThrownBy(() -> service.executeLoop(req))
                .isInstanceOf(RuntimeException.class);

        // Cancel tool was entered (proves add ran first)
        assertThat(cancelEntered.get()).isEqualTo(1);

        // Memory was applied despite cancel
        assertThat(store.applyCount.get()).isEqualTo(1);
        assertThat(store.entries).hasSize(1);
        assertThat(store.entries.get(0).text()).isEqualTo("before cancel");
    }

    // ---- R-MEM-2/3/5: fresh replay — change BETWEEN preview and completion (BUG 4) ----

    // UC-MEM-2
    // UC-MEM-4
    @Test
    @Timeout(60)
    void foreignWriteBetweenPreviewAndCompletionRejectsStaleTarget() {
        var store = new MemoryTestFixtures.InMemoryStore();
        store.entries.addAll(List.of(
                new WorkspaceGuideline("A", "2026-12-01"),
                new WorkspaceGuideline("B", "2026-12-01")));

        var tool = new MemoryTool(store, FIXED_CLOCK);
        tool.contextItem().render();

        var foreign = new ForeignWriteTool(store);

        var service = new ToolService(false);
        service.addTool(tool);
        service.addTool(foreign);

        // One round: memoryAdd "C", memoryRemove(1), foreignWrite inserts "F" at front
        // Preview passes (remove(1)=A looks valid), replay sees [F,A,B,C] → remove stale → rejected
        var round = new AtomicInteger();
        var model = MemoryTestFixtures.asModel(req -> {
            if (round.incrementAndGet() == 1) {
                return ChatResponse.builder().aiMessage(AiMessage.builder()
                        .toolExecutionRequests(List.of(
                                ToolExecutionRequest.builder().id("addC").name("memoryAdd")
                                        .arguments("{\"text\": \"C\"}").build(),
                                ToolExecutionRequest.builder().id("rm1").name("memoryRemove")
                                        .arguments("{\"index\": 1}").build(),
                                ToolExecutionRequest.builder().id("fw").name("foreignWrite")
                                        .arguments("{\"text\": \"F\"}").build()))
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

        // Single apply; foreign write + add C succeed, remove(1) rejected as stale
        assertThat(store.applyCount.get()).isEqualTo(1);
        assertThat(store.entries).extracting(WorkspaceGuideline::text)
                .containsExactly("F", "A", "B", "C");

        // Last memory result (rm1) names rejection and actual state
        var results = memory.getCopy().stream()
                .filter(m -> m instanceof ToolExecutionResultMessage)
                .map(m -> (ToolExecutionResultMessage) m)
                .toList();
        var rmResult = findByToolCallId(results, "rm1");
        assertThat(rmResult).isNotNull();
        assertThat(rmResult.text()).contains("Cannot remove entry 1: the memory has changed since shown");
        assertThat(rmResult.text()).contains("1. [2026-12-01] F");
        assertThat(rmResult.text()).contains("4. [2026-12-01] C");
    }

    // UC-MEM-4
    @Test
    @Timeout(60)
    void addRejectedWhenCapacityExceededAtReplay() {
        var store = new MemoryTestFixtures.InMemoryStore();
        // 199 entries — one short of capacity
        for (int i = 0; i < 199; i++) {
            store.entries.add(new WorkspaceGuideline("e" + i, "2026-12-01"));
        }

        var tool = new MemoryTool(store, FIXED_CLOCK);
        tool.contextItem().render();

        var foreign = new ForeignWriteTool(store);

        var service = new ToolService(false);
        service.addTool(tool);
        service.addTool(foreign);

        // Round: memoryAdd "X", foreignWrite adds entry #200
        // Preview for add sees 199 entries → allowed, replay sees 200 → rejected
        var round = new AtomicInteger();
        var model = MemoryTestFixtures.asModel(req -> {
            if (round.incrementAndGet() == 1) {
                return ChatResponse.builder().aiMessage(AiMessage.builder()
                        .toolExecutionRequests(List.of(
                                ToolExecutionRequest.builder().id("addX").name("memoryAdd")
                                        .arguments("{\"text\": \"X\"}").build(),
                                ToolExecutionRequest.builder().id("fw").name("foreignWrite")
                                        .arguments("{\"text\": \"over\"}").build()))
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

        // Apply ran once; foreign entry added, X rejected at capacity
        assertThat(store.applyCount.get()).isEqualTo(1);
        assertThat(store.entries).hasSize(200);
        assertThat(store.entries.stream().filter(e -> e.text().equals("X")).count()).isZero();

        // Last memory result (addX) names completion with rejection
        var results = memory.getCopy().stream()
                .filter(m -> m instanceof ToolExecutionResultMessage)
                .map(m -> (ToolExecutionResultMessage) m)
                .toList();
        var addXResult = findByToolCallId(results, "addX");
        assertThat(addXResult).isNotNull();
        assertThat(addXResult.text()).contains("Cannot add: 200 entry limit reached");
    }

    /** Preview rejects add when store is full at round start. */
    @Test
    // UC-MEM-4
    @Timeout(60)
    void addInRoundRejectedWhenFullAtRoundStart() {
        var store = new MemoryTestFixtures.InMemoryStore();
        for (int i = 0; i < 200; i++) {
            store.entries.add(new WorkspaceGuideline("e" + i, "2026-12-01"));
        }

        var tool = new MemoryTool(store, FIXED_CLOCK);
        tool.contextItem().render();

        var service = new ToolService(false);
        service.addTool(tool);

        var round = new AtomicInteger();
        var model = MemoryTestFixtures.asModel(req -> {
            if (round.incrementAndGet() == 1) {
                return ChatResponse.builder().aiMessage(AiMessage.builder()
                        .toolExecutionRequests(List.of(
                                ToolExecutionRequest.builder().id("add1").name("memoryAdd")
                                        .arguments("{\"text\": \"my entry\"}").build()))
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

        assertThat(store.applyCount.get()).isEqualTo(0);
        assertThat(store.entries).hasSize(200);
    }

    // ---- R-MEM-2/5: store failure ----

    @Test
    // UC-MEM-4
    @Timeout(60)
    void storeFailureIsReportedWithoutClaimingSuccess() {
        var store = new MemoryTestFixtures.InMemoryStore();
        store.failApply = true;
        store.entries.add(new WorkspaceGuideline("A", "2026-12-01"));

        var tool = new MemoryTool(store, FIXED_CLOCK);
        tool.contextItem().render();

        var service = new ToolService(false);
        service.addTool(tool);

        var round = new AtomicInteger();
        var model = MemoryTestFixtures.asModel(req -> {
            if (round.incrementAndGet() == 1) {
                return ChatResponse.builder().aiMessage(AiMessage.builder()
                        .toolExecutionRequests(List.of(
                                ToolExecutionRequest.builder().id("1").name("memoryAdd")
                                        .arguments("{\"text\": \"should fail\"}").build()))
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

        // No successful apply
        assertThat(store.applyCount.get()).isEqualTo(0);
        assertThat(store.entries).hasSize(1);

        // Result contains the error
        var results = memory.getCopy().stream()
                .filter(m -> m instanceof ToolExecutionResultMessage)
                .map(m -> ((ToolExecutionResultMessage) m).text())
                .toList();
        assertThat(results.stream().anyMatch(r -> r.contains("store failure") || r.contains("Completion error"))).isTrue();
    }

    // ---- helpers ----

    private static ToolExecutionResultMessage findByToolCallId(
            List<ToolExecutionResultMessage> results, String toolCallId) {
        return results.stream()
                .filter(r -> r.id().equals(toolCallId))
                .findFirst().orElse(null);
    }

    // ---- ForeignWriteTool ----

    /** Writes directly to the store, simulating a concurrent agent's memory change. */
    static class ForeignWriteTool implements org.sterl.llmpeon.tool.SmartTool {
        private final MemoryTestFixtures.InMemoryStore store;
        ForeignWriteTool(MemoryTestFixtures.InMemoryStore store) { this.store = store; }

        @Tool("inserts an entry at the front of the store (simulates concurrent agent)")
        public String foreignWrite(@P("text") String text) {
            // LangChain4j argument binding may yield null without -parameters compiler flag;
            // the fallback ensures the test works in both cases.
            var effectiveText = text != null ? text : "F";
            store.entries.add(0, new WorkspaceGuideline(effectiveText, "2026-12-01"));
            return "foreign write done";
        }

        @Override public void withToolRequest(ToolLoopRequest request) {}
    }

    // ---- CancelTool ----

    static class CancelTool implements org.sterl.llmpeon.tool.SmartTool {
        private final Runnable beforeCancel;
        CancelTool(Runnable beforeCancel) { this.beforeCancel = beforeCancel; }

        @Tool("cancels the round")
        public String cancel() {
            beforeCancel.run();
            throw new CancellationException("user canceled");
        }

        @Override public void withToolRequest(ToolLoopRequest request) {}
    }
}
