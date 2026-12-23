package org.sterl.llmpeon.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sterl.llmpeon.StreamMock;
import org.sterl.llmpeon.agent.model.ContextInput;
import org.sterl.llmpeon.agent.model.TaggedInput;
import org.sterl.llmpeon.ai.AgentModelConfig;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.compact.CompactConstants;
import org.sterl.llmpeon.compact.CompactFeedback;
import org.sterl.llmpeon.context.ContextItem;
import org.sterl.llmpeon.context.SimpleContextItem;
import org.sterl.llmpeon.memory.FileAgentHistoryStore;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.model.CompactResult;
import org.sterl.llmpeon.queuedmessages.UserMessageQueue;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.shared.ChatMessageUtil;
import org.sterl.llmpeon.streaming.AiCancellationException;
import org.sterl.llmpeon.tool.ToolService;
import org.sterl.llmpeon.tool.model.SimpleMessage;
import org.sterl.llmpeon.tool.model.SimpleMessage.Type;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;

class AbstractAgentTest {

    private StreamMock streamMock;

    @BeforeEach
    void beforeEach() {
        streamMock = new StreamMock();
    }

    /**
     * Rule 2: FIFO Queue Chaining — queued messages are consumed sequentially through call().
     */
    @Test
    void testQueuedMessagesChainedFifo() throws InterruptedException {
        // GIVEN — agent with mock model; latch to queue messages during first doCall
        CountDownLatch callStarted = new CountDownLatch(1);
        CountDownLatch canProceed = new CountDownLatch(1);

        var config = LlmConfig.builder().model("mock").build();
        var mockModel = streamMock.buildMock(r -> {
            try {
                callStarted.countDown();
                canProceed.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return ChatResponse.builder().aiMessage(AiMessage.aiMessage("OK")).build();
        });

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        // AND — a fixed 14:32 clock so the Rule 9 marker time is deterministic
        agent.setMessageQueue(new UserMessageQueue(10_000, fixedClock1432()));
        List<String> toolLines = new ArrayList<>();
        var monitor = new AiMonitor() {
            // below an agent entry TOOL lines arrive as SimpleMessages — OwnerMonitor builds them and
            // never calls onTool on its delegate (ADR-0078); both channels feed one list
            @Override public void onChatResponse(SimpleMessage m) { if (m.role() == Type.TOOL) toolLines.add(m.message()); }
            @Override public void onTool(String message) { toolLines.add(message); }
        };

        // WHEN — start call on background thread, queue msg2+msg3 during execution
        Thread callerThread = new Thread(() -> agent.call("msg1", monitor));
        callerThread.start();

        callStarted.await(5, TimeUnit.SECONDS);
        agent.queueMessage("msg2");
        agent.queueMessage("msg3");
        canProceed.countDown();

        callerThread.join(10_000);

        // THEN — all messages processed sequentially; msg2+msg3 merge per batch window (Rule 1),
        // but each queue entry triggers its own doCall in FIFO order
        var memory = agent.getMemory().getCopy();
        List<String> userTexts = extractUserTexts(memory);
        assertThat(userTexts).hasSize(2);
        
        assertThat(userTexts.get(0)).contains("msg1");
        // AND — the burst's onTool line carries the FIRST entry's queued time (Rule 9)
        assertThat(toolLines).contains("Reading queued User message: msg2"
                + System.lineSeparator() + "msg3 (queued 14:32)");
        // AND — the LLM payload marker carries the same time, text unchanged after the prefix
        assertThat(userTexts.get(1)).contains("[Queued Message] (14:32):", "msg2", "msg3");
        
    }

    /**
     * The fire-and-forget queue path: a call() arriving while a turn is running must queue and must
     * leave that turn's working flag alone — a shared agent (web front-end, delegate) sends from its
     * own thread per input and never through queueMessage(). Mutation guard: a finally that releases
     * the flag without the acquired check clears the running turn's flag, so the next caller wins
     * the CAS and overtakes it with a second provider request on the same memory; both the
     * still-working assertion and the no-overtake assertion below go red.
     */
    @Test
    void callWhileWorkingKeepsRunningTurnsWorkingFlag() throws InterruptedException {
        // GIVEN — a turn parked inside the provider call, so the flag is provably held
        CountDownLatch firstRequest = new CountDownLatch(1);
        CountDownLatch furtherRequest = new CountDownLatch(1);
        CountDownLatch canProceed = new CountDownLatch(1);

        var config = LlmConfig.builder().model("mock").build();
        var mockModel = streamMock.buildMock(r -> {
            if (streamMock.getCallCount() == 1) firstRequest.countDown();
            else furtherRequest.countDown();
            try {
                canProceed.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return ChatResponse.builder().aiMessage(AiMessage.aiMessage("OK")).build();
        });
        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());

        var runningTurn = new Thread(() -> agent.call("first input", monitor -> {}));
        runningTurn.start();
        assertThat(firstRequest.await(5, TimeUnit.SECONDS)).isTrue();

        // WHEN — a second input arrives while the first turn still holds the flag
        assertThat(agent.call("second input", monitor -> {})).isNull();

        // THEN — it waited instead of running: the turn still owns the flag
        assertThat(agent.isWorking()).isTrue();
        assertThat(agent.getQueuedMessageCount()).isEqualTo(1);

        // AND — a further input joins the same queue instead of overtaking the running turn
        var third = new Thread(() -> agent.call("third input", monitor -> {}));
        third.start();
        third.join(2_000);
        assertThat(furtherRequest.await(250, TimeUnit.MILLISECONDS))
                .as("no provider request overtakes the running turn").isFalse();
        assertThat(streamMock.getCallCount()).as("still exactly one request at the provider")
                .isEqualTo(1);
        assertThat(agent.isWorking()).isTrue();

        // AND — after its turn the same agent answers what waited, marked as queued (Rule 9)
        canProceed.countDown();
        runningTurn.join(10_000);
        assertThat(streamMock.getCallCount()).as("the queued burst is answered in one follow-up")
                .isEqualTo(2);
        assertThat(extractUserTexts(agent.getMemory().getCopy()))
                .anySatisfy(text -> assertThat(text).contains("[Queued Message]", "second input",
                        "third input"));
    }

    /**
     * Rule 4: Abort — doCall adds message to memory before LLM call, so the failing message
     * is already in memory. handleAbortAndDrain only drains messages still sitting in queue.
     */
    @Test
    void testAbortAddsMessageBeforeThrowing() throws InterruptedException {
        // GIVEN — mock succeeds on first call, throws on second; latch for synchronization
        CountDownLatch callStarted = new CountDownLatch(1);
        CountDownLatch canProceed = new CountDownLatch(1);
        var ex = new AtomicReference<Throwable>();

        List<ChatMessage> sendMsg = new ArrayList<>();
        var config = LlmConfig.builder().model("mock").build();
        var mockModel = streamMock.buildMock(r -> {
            callStarted.countDown();
            sendMsg.addAll(r.messages());
            try {
                canProceed.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            throw new AiCancellationException("Abbort", null, null);
        });

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        AtomicReference<String> toolMessage = new AtomicReference<>();
        var monitor = new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage m) { if (m.role() == Type.TOOL) toolMessage.set(m.message()); }
            @Override public void onTool(String message) { toolMessage.set(message); }
        };

        // WHEN — queue msg2+msg3 during first doCall, second call aborts
        Thread callerThread = new Thread(() -> agent.call("msg1", monitor));
        callerThread.start();
        callerThread.setUncaughtExceptionHandler( (t, e) -> ex.set(e));
        callStarted.await(5, TimeUnit.SECONDS);

        // AND
        agent.queueMessage("msg2");
        agent.call("msg3", monitor); // merged into one entry by batch window
        // AND go
        canProceed.countDown();

        callerThread.join(10_000);

        // THEN
        assertThat(ex.get()).isNotNull();
        assertThat(ex.get().getMessage()).isEqualTo("Abbort");
        
        // AND
        assertThat(sendMsg).hasSize(2);
        assertThat(ChatMessageUtil.toString(sendMsg.getLast())).contains("msg1");
        assertThat(ChatMessageUtil.toString(sendMsg.getLast())).doesNotContain("msg2");
        assertThat(ChatMessageUtil.toString(sendMsg.getLast())).doesNotContain("msg3");

        // AND
        var memory = agent.getMemory().getCopy();
        List<String> userTexts = extractUserTexts(memory);
        assertThat(userTexts).hasSize(1);
        assertThat(userTexts.get(0)).contains("msg1", "msg2", "msg3");

        // AND — no drain TOOL message (queue was empty when abort hit — pollNext already consumed)
        assertThat(toolMessage.get()).contains("1 queued message");
        // AND — working flag cleared by finally block
        assertThat(agent.isWorking()).isFalse();
    }

    /**
     * Rule 4: Abort drains messages still in queue AFTER the failing message was consumed.
     * Uses latch on second doCall to queue additional messages between pollNext and doCall throw.
     */
    @Test
    void testAbortDrainsRemainingQueueOnNextTurn() throws InterruptedException {
        // GIVEN — mock succeeds once, then waits before throwing; lets us queue during 2nd iteration
        var config = LlmConfig.builder().model("mock").build();
        List<ChatMessage> messages = new ArrayList<>();
        var mockModel = streamMock.buildMock(r -> {
            messages.addAll(r.messages());
            return ChatResponse.builder().aiMessage(AiMessage.aiMessage("OK")).build();
        });

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        AtomicReference<String> toolMessage = new AtomicReference<>();
        var monitor = new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage m) { if (m.role() == Type.TOOL) toolMessage.set(m.message()); }
            @Override public void onTool(String message) { toolMessage.set(message); }
        };

        // AND we have still pending messages Pre-queue msg2
        agent.queueMessage("old message");

        // WHEN
        agent.call("next message", monitor);


        // THEN
        var msg = ChatMessageUtil.toString(messages.get(1));
        assertThat(msg).contains("old message");
        assertThat(msg).contains("next message");

        // AND
        msg = ChatMessageUtil.toString(agent.getMemory().getLastOf(UserMessage.class));
        assertThat(msg).contains("old message");
        assertThat(msg).contains("next message");
        
        // ADN
        assertThat(streamMock.getCallCount()).isOne();

        // AND
        assertThat(toolMessage.get()).isNull();
    }

    /** ADR-0041 R2: historyFile(stateDir, name) derives stateDir/<agent>-history.jsonl directly. */
    @Test
    void historyFile_derivesFromStateDir(@TempDir Path stateDir) {
        // GIVEN / WHEN
        var file = AbstractAgent.historyFile(stateDir, "Dev");

        // THEN — no state segment, file directly in the injected dir
        assertThat(file).isEqualTo(stateDir.resolve("Dev-history.jsonl"));
    }

    /** safeAgentName: special characters in the agent name are sanitized for the file name. */
    @Test
    void historyFile_sanitizesSpecialCharactersInAgentName(@TempDir Path stateDir) {
        // GIVEN / WHEN
        var file = AbstractAgent.historyFile(stateDir, "My Agent/Name?");

        // THEN
        assertThat(file).isEqualTo(stateDir.resolve("My_Agent_Name_-history.jsonl"));
    }

    @Test
    void clearDeletesOnlyThisAgentsPersistedHistory(@TempDir Path stateDir) throws Exception {
        // GIVEN — the injected stateDir contains the history files directly (ADR-0041 R2)
        var devStore = new FileAgentHistoryStore(stateDir.resolve("Dev-history.jsonl"));
        var planStore = new FileAgentHistoryStore(stateDir.resolve("Plan-history.jsonl"));
        var config = LlmConfig.builder().model("mock").build();
        var devAgent = new AiDevAgent(new ConfiguredChatModel(config, streamMock.buildMock(r -> ChatResponse.builder().aiMessage(AiMessage.from("ok")).build())), new ToolService(), stateDir);
        var planAgent = new AiPlanAgent(new ConfiguredChatModel(config, streamMock.buildMock(r -> ChatResponse.builder().aiMessage(AiMessage.from("ok")).build())), new ToolService(), stateDir);
        devAgent.addMessage(UserMessage.from("dev"));
        planAgent.addMessage(UserMessage.from("plan"));
        devAgent.queueMessage("queued");

        // WHEN
        devAgent.clear();

        // THEN
        assertThat(devAgent.getMemory().getCopy()).isEmpty();
        assertThat(devAgent.getQueuedMessageCount()).isZero();
        assertThat(Files.exists(devStore.historyFile())).isFalse();
        assertThat(Files.exists(planStore.historyFile())).isTrue();
    }

    /**
     * issue-05 (TODO in AbstractAgent.clear): clear() resets the cached systemMessage — a static
     * context whose rendered content changed is picked up on the next call. The content is changed
     * WITHOUT setStaticContext (which would invalidate the cache on its own) so only clear() can
     * force the rebuild.
     */
    @Test
    void test_clear_resetsSystemPromptCache() {
        // GIVEN — agent whose static context renders a mutable value
        var config = LlmConfig.builder().model("mock").build();
        List<List<ChatMessage>> sent = new ArrayList<>();
        var mockModel = streamMock.buildMock(r -> {
            sent.add(new ArrayList<>(r.messages()));
            return ChatResponse.builder().aiMessage(AiMessage.aiMessage("OK")).build();
        });
        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        var content = new AtomicReference<>("old context");
        agent.setStaticContext(List.of((ContextItem) () -> new ContextInput("context", content.get())));

        // WHEN — call 1 builds the system prompt with the old content
        agent.call("first", monitor -> {});

        // AND — the static context's rendered content changes (no setStaticContext → cache stays)
        content.set("new context");

        // AND — clear() must invalidate the cached system prompt
        agent.clear();

        // WHEN — call 2 rebuilds the system prompt
        agent.call("second", monitor -> {});

        // THEN — call 2's system message carries the NEW content, not the stale one
        assertThat(systemMessageOf(sent.get(1))).contains("new context").doesNotContain("old context");

        // AND — call 1's system message carried the OLD content
        assertThat(systemMessageOf(sent.get(0))).contains("old context");
    }

    /** Extracts the system message text from a captured request. */
    private static String systemMessageOf(List<ChatMessage> messages) {
        return messages.stream()
                .filter(m -> m instanceof SystemMessage)
                .map(SystemMessage.class::cast)
                .map(SystemMessage::text)
                .findFirst()
                .orElseThrow();
    }

    /** tokenContextUsedInPercent() calculates percentage relative to autoCompactAfter budget. */
    @Test
    void tokenContextUsedInPercent_calculatesCorrectly() {
        // GIVEN — 50% of 8000 budget used
        var config = LlmConfig.builder().model("mock").autoCompactAfter(8000).build();
        var model = new ConfiguredChatModel(config, streamMock.buildMock(r -> null));
        ThreadSafeMemory testMemory = new ThreadSafeMemory() {
            @Override public int getTotalTokenUsed() { return 4000; }
        };
        
        var agent = new AbstractAgent(model, new ToolService(), testMemory) {
            @Override public String getName() { return "test"; }
            @Override public String getSystemPrompt() { return "test"; }
        };
        
        // WHEN
        int percent = agent.tokenContextUsedInPercent();
        
        // THEN
        assertThat(percent).isEqualTo(50);
    }

    /** tokenContextUsedInPercent() returns 0 for very small context (<100 tokens). */
    @Test
    void tokenContextUsedInPercent_returnsZeroForSmallContext() {
        // GIVEN
        var config = LlmConfig.builder().model("mock").autoCompactAfter(8000).build();
        var model = new ConfiguredChatModel(config, streamMock.buildMock(r -> null));
        ThreadSafeMemory testMemory = new ThreadSafeMemory() {
            @Override public int getTotalTokenUsed() { return 50; }
        };
        
        var agent = new AbstractAgent(model, new ToolService(), testMemory) {
            @Override public String getName() { return "test"; }
            @Override public String getSystemPrompt() { return "test"; }
        };
        
        // WHEN & THEN
        assertThat(agent.tokenContextUsedInPercent()).isZero();
    }

    private List<String> extractUserTexts(List<ChatMessage> messages) {
        return messages.stream()
                .filter(m -> m instanceof UserMessage)
                .map(UserMessage.class::cast)
                .map(u -> ChatMessageUtil.toString(u.contents()).stripTrailing())
                .toList();
    }

    /** A fixed clock at 14:32 UTC for deterministic Rule 9 queued-time assertions. */
    private static Clock fixedClock1432() {
        return Clock.fixed(Instant.parse("2026-09-23T14:32:00Z"), ZoneOffset.UTC);
    }

    /** compactContext clears memory, invalidates systemMessage, restores turn context, then re-seeds
     *  the one marker-block message (R-CC-9). */
    @Test
    void test_compactContext_clearsMemoryAndRestoresTurnContext() {
        // GIVEN
        var config = LlmConfig.builder().model("mock").build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("compressed summary")).build());

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        // AND we need at least 3 messages (R16 guard)
        agent.addMessage(UserMessage.from("old message"));
        agent.addMessage(AiMessage.from("AI response message"));
        agent.addMessage(UserMessage.from("one more"));

        // Set turn context supplier
        agent.setTurnContextSupplier(() -> List.of(new SimpleContextItem("turn context item")));

        // WHEN
        agent.compact(monitor -> {}, null);

        // THEN — memory cleared and re-seeded to exactly ONE message: the turn context first, the
        // marker block (marker + summary) as its last TextContent
        var memory = agent.getMemory().getCopy();
        assertThat(memory).hasSize(1);
        assertThat(memory.get(0)).isInstanceOf(UserMessage.class);
        assertThat(ChatMessageUtil.toString(memory.get(0))).contains("turn context item");
        assertThat(UserMessages.lastText((UserMessage) memory.get(0)))
                .startsWith(CompactConstants.REINSERT_MARKER)
                .endsWith("compressed summary");
    }

    /** A compact leaves exactly 1 message — a direct re-compact is a no-op with no second LLM call
     *  (mutation guard: MIN_COMPACT_MESSAGES back to 1 ⇒ the second call fires the LLM). */
    @Test
    void compact_secondCallDirectlyAfterCompact_isNoop() {
        // GIVEN — 3 messages so the first compact actually runs
        var config = LlmConfig.builder().model("mock").build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("compressed summary")).build());
        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        agent.addMessage(UserMessage.from("m1"));
        agent.addMessage(AiMessage.from("m2"));
        agent.addMessage(UserMessage.from("m3"));

        // WHEN — first compact runs
        var first = agent.compact(monitor -> {}, null);
        var afterFirst = agent.getMemory().getCopy();

        // AND — second compact directly after
        var second = agent.compact(monitor -> {}, null);

        // THEN — first compacted to exactly 1 (the marker block + summary), second is a no-op
        assertThat(first.status()).isEqualTo(CompactResult.Status.COMPACTED);
        assertThat(afterFirst).hasSize(1);
        assertThat(afterFirst.get(0)).isInstanceOf(UserMessage.class);
        assertThat(second.status()).isEqualTo(CompactResult.Status.SKIPPED_SMALL);
        assertThat(agent.getMemory().getCopy()).isEqualTo(afterFirst);
        // AND — exactly one LLM call (the first compact's compressor), none for the no-op
        assertThat(streamMock.getCallCount()).isEqualTo(1);

        // AND — the no-op compact (guard return under the flag) released its flag acquisition (R-CT-1)
        assertThat(agent.isWorking()).isFalse();
    }

    // UC-CT-1
    @Test
    void compactHoldsWorkingFlagDuringCompressorCall() {
        // GIVEN — 3 messages so the compact actually runs
        var agentRef = new AtomicReference<AiDevAgent>();
        var workingDuringCompressor = new AtomicReference<Boolean>();
        var config = LlmConfig.builder().model("mock").build();
        var mockModel = streamMock.buildMock(r -> {
            workingDuringCompressor.set(agentRef.get().isWorking());
            return ChatResponse.builder().aiMessage(AiMessage.aiMessage("compressed summary")).build();
        });
        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        agentRef.set(agent);
        agent.addMessage(UserMessage.from("m1"));
        agent.addMessage(AiMessage.from("m2"));
        agent.addMessage(UserMessage.from("m3"));

        // WHEN
        var compacted = agent.compact(monitor -> {}, null);

        // THEN — the agent is working during the compressor call and released afterwards
        assertThat(compacted.status()).isEqualTo(CompactResult.Status.COMPACTED);
        assertThat(workingDuringCompressor.get()).isTrue();
        assertThat(agent.isWorking()).isFalse();
    }

    // UC-CT-1
    /**
     * Companion pin to {@link #compactHoldsWorkingFlagDuringCompressorCall}: alone this test
     * would be green without the feature (a compact that holds no flag has nothing to
     * release). It only counts as mutation protection together with the happy-path test —
     * that one proves the flag is acquired, this one that it is released on failure.
     */
    @Test
    void compactFailedReleasesWorkingFlag() {
        // GIVEN — 3 messages; the compressor call throws
        var config = LlmConfig.builder().model("mock").build();
        var mockModel = streamMock.buildMock(r -> {
            throw new IllegalStateException("compressor exploded");
        });
        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        agent.addMessage(UserMessage.from("m1"));
        agent.addMessage(AiMessage.from("m2"));
        agent.addMessage(UserMessage.from("m3"));

        // WHEN — the compact fails
        assertThatThrownBy(() -> agent.compact(monitor -> {}, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("compressor exploded");

        // THEN — the flag is released by the finally
        assertThat(agent.isWorking()).isFalse();
    }

    // UC-CT-6
    @Test
    void isCompactingDuringCompressorCall() {
        // GIVEN — 3 messages so the compact really runs
        var agentRef = new AtomicReference<AiDevAgent>();
        var compactingDuringCompressor = new AtomicReference<Boolean>();
        var workingDuringCompressor = new AtomicReference<Boolean>();
        var config = LlmConfig.builder().model("mock").build();
        var mockModel = streamMock.buildMock(r -> {
            compactingDuringCompressor.set(agentRef.get().isCompacting());
            workingDuringCompressor.set(agentRef.get().isWorking());
            return ChatResponse.builder().aiMessage(AiMessage.aiMessage("compressed summary")).build();
        });
        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        agentRef.set(agent);
        agent.addMessage(UserMessage.from("m1"));
        agent.addMessage(AiMessage.from("m2"));
        agent.addMessage(UserMessage.from("m3"));

        // WHEN
        var compacted = agent.compact(monitor -> {}, null);

        // THEN — own Compact-Status for the duration of the compressor call (R-CT-4), and the
        // working lock (R-CT-1) untouched by it
        assertThat(compacted.status()).isEqualTo(CompactResult.Status.COMPACTED);
        assertThat(compactingDuringCompressor.get()).as("compacting during the compressor call").isTrue();
        assertThat(workingDuringCompressor.get()).as("still working, too — the lock stays").isTrue();
        assertThat(agent.isCompacting()).as("cleared after the compact").isFalse();
    }

    // UC-CT-6
    /**
     * Companion pin to {@link #isCompactingDuringCompressorCall}: alone it would be green without
     * the feature (a compact that never flags has nothing to clear). Together the two pin the
     * finally-clear — the mutation here is dropping that finally, which turns this test red.
     */
    @Test
    void compactingClearedOnFailedCompact() {
        // GIVEN — 3 messages; the compressor call throws
        var config = LlmConfig.builder().model("mock").build();
        var mockModel = streamMock.buildMock(r -> {
            throw new IllegalStateException("compressor exploded");
        });
        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        agent.addMessage(UserMessage.from("m1"));
        agent.addMessage(AiMessage.from("m2"));
        agent.addMessage(UserMessage.from("m3"));

        // WHEN — the compact fails
        assertThatThrownBy(() -> agent.compact(monitor -> {}, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("compressor exploded");

        // THEN — no dangling 🟡: the agent is usable again (R-CT-4)
        assertThat(agent.isCompacting()).isFalse();
    }

    // UC-CT-6
    /**
     * The R16 skip must never show a Compact-Status: the 🟡 flag is set only behind the
     * MIN_COMPACT_MESSAGES guard. Mutation guard: setting the flag before the guard return (so no
     * clear runs for the skip) turns the roster assertion red.
     */
    @Test
    void skipDoesNotFlagCompacting() {
        // GIVEN — 2 messages, the state right after a compact: the guard returns before any LLM call
        var agent = new AiDevAgent(new ConfiguredChatModel(LlmConfig.builder().model("mock").build(),
                streamMock.buildMock(r -> ChatResponse.builder()
                        .aiMessage(AiMessage.aiMessage("must not be called")).build())),
                new ToolService());
        agent.addMessage(UserMessage.from("m1"));
        agent.addMessage(AiMessage.from("m2"));

        // WHEN
        var result = agent.compact(monitor -> {}, null);

        // THEN — skipped, no LLM call, and no 🟡 anywhere (flag nor roster row)
        assertThat(result.status()).isEqualTo(CompactResult.Status.SKIPPED_SMALL);
        assertThat(streamMock.getCallCount()).isZero();
        assertThat(agent.isCompacting()).isFalse();
        assertThat(AiAgentStatusModel.rows(List.of(agent)))
                .as("a skipped compact never renders a Compact-Status")
                .noneMatch(AiAgentStatusModel.Entry::compacting);
    }

    // UC-CT-2
    /**
     * Regression pin (green before the CAS change — the in-loop compact already kept the
     * turn's flag; the test exists to fix that behavior against future regressions): an
     * in-loop auto-compact must not release the turn's working flag. Mutation guard: a
     * naive finally { working.set(false) } without the acquired check releases it
     * mid-turn and turns this test red.
     */
    @Test
    void inLoopCompactDoesNotReleaseTurnsWorkingFlag() {
        // GIVEN — the counter starts BELOW the raw budget (50 ≤ 100: the pre-turn check R-CC-20
        // does not fire) and the tool round's response sets it over (101 > 100) so the in-loop
        // direct compact fires after the tool round; call 1 is a tool round (unknown "probe" —
        // same pattern as ToolServiceDirectCompactTest), call 2 is the turn's own LLM call
        // where isWorking() is read
        var config = LlmConfig.builder()
                .model("mock")
                .autoCompactAfter(100)
                .modelConfigs(Map.of(AgentModelConfig.COMPACT,
                        new AgentModelConfig(null, null, "compact-model", null, null, null)))
                .build();
        var callCount = new AtomicInteger();
        var compactCalls = new AtomicInteger();
        var counter = new AtomicInteger(50); // below budget: the pre-turn check must not fire
        var workingDuringTurnCall = new AtomicReference<Boolean>();
        var agentRef = new AtomicReference<AbstractAgent>();
        var mockModel = streamMock.buildMock(r -> {
            if ("compact-model".equals(r.modelName())) {
                compactCalls.incrementAndGet(); // the in-loop compressor call
                return ChatResponse.builder().aiMessage(AiMessage.from("Summary of the session")).build();
            }
            if (callCount.incrementAndGet() == 1) {
                // tool round -> after it the state-based decision fires the direct in-loop compact
                counter.set(101); // the provider usage pushes the counter over the raw budget
                return ChatResponse.builder()
                        .aiMessage(AiMessage.builder()
                                .toolExecutionRequests(List.of(ToolExecutionRequest.builder()
                                        .id("1").name("probe").arguments("{}").build()))
                                .build())
                        .tokenUsage(new TokenUsage(101, 0, 101))
                        .build();
            }
            workingDuringTurnCall.set(agentRef.get().isWorking()); // the turn's own LLM call
            return ChatResponse.builder().aiMessage(AiMessage.from("OK")).build();
        });
        var memory = new ThreadSafeMemory() {
            @Override public int getTotalTokenUsed() { return counter.get(); }
        };
        // 4 messages — R-CC-8: the auto-gate fires only above MIN_COMPACT_MESSAGES (3)
        memory.add(UserMessage.from("m1"));
        memory.add(AiMessage.from("m2"));
        memory.add(UserMessage.from("m3"));
        memory.add(AiMessage.from("m4"));
        var agent = new AbstractAgent(
                new ConfiguredChatModel(config, mockModel), new ToolService(), memory) {
            @Override public String getName() { return "test"; }
            @Override public String getSystemPrompt() { return "test"; }
        };
        agentRef.set(agent);

        // WHEN — one turn; the in-loop compact (after the call-1 tool round) must not drop the flag
        agent.call("test", monitor -> {});

        // THEN — the in-loop compact actually fired (compressor called once), the flag survived it
        // (still working during the turn's own LLM call), and was released only after call()
        assertThat(compactCalls.get()).isEqualTo(1);
        assertThat(workingDuringTurnCall.get()).isTrue();
        assertThat(agent.isWorking()).isFalse();
    }

    /**
     * Flush-point pin for the deferred chat reset (R-CT-7): {@code onCallStart} must fire AFTER the
     * turn's message entered the memory — it is the event a view rebuilds on, and a rebuild before
     * the add loses the question the user just sent. Mutation guard: moving the emission back in
     * front of the memory add leaves the memory empty here and turns this red.
     */
    @Test
    void onCallStartSeesUserMessageInMemory() {
        // GIVEN — a monitor reading the agent's memory from inside onCallStart
        var config = LlmConfig.builder().model("mock").build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("OK")).build());
        var agentRef = new AtomicReference<AbstractAgent>();
        var userMessagesAtCallStart = new ArrayList<String>();
        var monitor = new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage m) {}
            @Override public void onCallStart(String userMessage) {
                userMessagesAtCallStart.addAll(extractUserTexts(agentRef.get().getMemory().getCopy()));
            }
        };
        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        agentRef.set(agent);

        // WHEN — one turn
        agent.call("the fresh question", monitor);

        // THEN — the event sees the fresh question in the memory: rebuilding from the memory at this
        // point cannot lose it
        assertThat(userMessagesAtCallStart).containsExactly("the fresh question");
    }

    // UC-CT-4
    @Test
    void callNullInitialWithQueuedProcessesQueueAsPayload() {
        // GIVEN — a queued message, no initial message (compact follow-up send)
        var config = LlmConfig.builder().model("mock").build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("OK")).build());
        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        // AND — a fixed 14:32 clock so the Rule 9 marker time is deterministic
        agent.setMessageQueue(new UserMessageQueue(10_000, fixedClock1432()));
        agent.queueMessage("q1");

        // WHEN
        agent.call((String) null, monitor -> {});

        // THEN — the drained queue becomes the payload, marked like the in-loop pollNext
        List<String> userTexts = extractUserTexts(agent.getMemory().getCopy());
        assertThat(userTexts).hasSize(1);
        assertThat(userTexts.get(0)).contains("[Queued Message] (14:32):", "q1");
        // AND — no literal "null" concatenated into the prompt (pre-fix defect)
        assertThat(userTexts.get(0)).doesNotContain("null");
        // AND — exactly one LLM call for the queued payload
        assertThat(streamMock.getCallCount()).isEqualTo(1);
    }

    /**
     * Rule 8.2: while a turn works, the „!"-override goes to the urgent lane of the queue — the
     * memory is untouched (no injection) and no second turn starts.
     */
    @Test
    void urgentMessageGoesToTheQueueNotToTheMemory() throws InterruptedException {
        // GIVEN — a turn parked inside its model call
        try (var parked = parkedTurn(monitor -> {}, new UserMessageQueue(10_000, fixedClock1432()))) {
            assertThat(parked.awaitParked()).as("the turn really is working — else this proves nothing").isTrue();

            // WHEN — the urgent message arrives mid-turn, the way AIChatView routes it
            parked.agent().queueUrgentMessage("bitte abbrechen");

            // THEN — it waits in the queue …
            assertThat(parked.agent().getQueuedMessageCount()).isEqualTo(1);
            // AND — nothing was injected: the running turn cannot see it in the memory …
            var userTexts = extractUserTexts(parked.agent().getMemory().getCopy());
            assertThat(userTexts).containsExactly("start");
            assertThat(userTexts).noneMatch(t -> t.contains("bitte abbrechen"));
            // AND — and no second turn started: the parked call is still the only one
            assertThat(parked.agent().isWorking()).isTrue();
            assertThat(streamMock.getCallCount()).isEqualTo(1);
        }
    }

    /**
     * Rule 8.3: a turn that ends without an urgent entry ever being consumed hands it to the
     * follow-up turn — with the Rule 9 marker and disclosure line, so the delivery is visible.
     */
    @Test
    void urgentEntryWithoutToolUseBecomesTheNextTurn() throws InterruptedException {
        // GIVEN — a turn parked inside its model call, no tools involved
        List<String> toolLines = new ArrayList<>();
        var monitor = new AiMonitor() {
            // below an agent entry TOOL lines arrive as SimpleMessages — OwnerMonitor builds them and
            // never calls onTool on its delegate (ADR-0078); both channels feed one list
            @Override public void onChatResponse(SimpleMessage m) { if (m.role() == Type.TOOL) toolLines.add(m.message()); }
            @Override public void onTool(String message) { toolLines.add(message); }
        };
        try (var parked = parkedTurn(monitor, new UserMessageQueue(10_000, fixedClock1432()))) {
            assertThat(parked.awaitParked()).as("the turn really is working").isTrue();

            // WHEN
            parked.agent().queueUrgentMessage("bitte abbrechen");
            parked.release();
            parked.running().join(10_000);

            // THEN — the urgent entry became the next turn's payload, marked like any queued entry …
            assertThat(extractUserTexts(parked.agent().getMemory().getCopy()))
                    .element(1).asString().contains("[Queued Message] (14:32):", "bitte abbrechen");
            // AND — its consumption was disclosed with the queue time (Rule 9) …
            assertThat(toolLines).contains("Reading queued User message: bitte abbrechen (queued 14:32)");
            // AND — … and it was consumed exactly once: no second marker at the turn's end.
            assertThat(parked.agent().getQueuedMessageCount()).isZero();
            assertThat(streamMock.getCallCount()).isEqualTo(2);
        }
    }

    /**
     * Rule 8.3: the urgent lane only gets there earlier, it never jumps the order — follow-up turns
     * consume both lanes strictly by insertion time.
     */
    @Test
    void followUpsKeepInsertionOrderAcrossLanes() throws InterruptedException {
        // GIVEN — a parked turn and a clock stepping a minute per read: every entry gets its own
        // deterministic time (14:32 / 14:33 / 14:34) without sleeping
        try (var parked = parkedTurn(monitor -> {}, new UserMessageQueue(10_000, new MinuteSteppingClock()))) {
            assertThat(parked.awaitParked()).as("the turn really is working").isTrue();

            // WHEN — normal, urgent, normal
            parked.agent().queueMessage("n1");
            parked.agent().queueUrgentMessage("u1");
            parked.agent().queueMessage("n2");
            parked.release();
            parked.running().join(10_000);

            // THEN — one follow-up turn per entry, in the order they arrived across both lanes
            assertThat(extractUserTexts(parked.agent().getMemory().getCopy()))
                    .containsExactly("start",
                            "[Queued Message] (14:32): n1",
                            "[Queued Message] (14:33): u1",
                            "[Queued Message] (14:34): n2");
        }
    }

    /**
     * Rule 12: the {@code askUser} answer takes BOTH lanes with it — every entry once, in the order
     * they arrived across the lanes, each one disclosed, none left for a follow-up turn.
     */
    @Test
    void takeAllMessagesDrainsBothLanesInInsertionOrder() {
        // GIVEN — normal, urgent, normal on a clock stepping a minute per read (14:32/14:33/14:34),
        // so each entry gets its own entry instead of a batch-join
        List<String> toolLines = new ArrayList<>();
        var monitor = new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage m) { if (m.role() == Type.TOOL) toolLines.add(m.message()); }
        };
        var agent = new AiDevAgent(
                new ConfiguredChatModel(LlmConfig.builder().model("mock").build(),
                        streamMock.buildMock(r -> ChatResponse.builder().aiMessage(AiMessage.aiMessage("OK")).build())),
                new ToolService());
        agent.setMessageQueue(new UserMessageQueue(10_000, new MinuteSteppingClock()));
        agent.queueMessage("n1");
        agent.queueUrgentMessage("u1");
        agent.queueMessage("n2");

        // WHEN — what askUser asks for
        var lines = agent.takeAllMessages(monitor);

        // THEN — one line per entry over both lanes, ordered by arrival (D5: the urgent lane never
        // jumps the normal one) …
        assertThat(lines).containsExactly(
                "(queued 14:32): n1",
                "(queued 14:33): u1",
                "(queued 14:34): n2");
        // AND — every delivery disclosed with its queue time (Rule 9) …
        assertThat(toolLines).containsExactly(
                "Reading queued User message: n1 (queued 14:32)",
                "Reading queued User message: u1 (queued 14:33)",
                "Reading queued User message: n2 (queued 14:34)");
        // AND — consumed finally, so no follow-up turn can be spawned from these entries.
        assertThat(agent.getQueuedMessageCount()).isZero();
    }


    /** A turn started on its own thread and parked inside the model call — the state a „!" arrives in. */
    private record ParkedTurn(AiDevAgent agent, Thread running, CountDownLatch callStarted,
            CountDownLatch canProceed) implements AutoCloseable {

        boolean awaitParked() throws InterruptedException {
            return callStarted.await(5, TimeUnit.SECONDS);
        }

        /** Lets the parked model call answer — later iterations run unblocked. */
        void release() {
            canProceed.countDown();
        }

        /** Never leaves a parked turn behind, whatever the assertions in between did. */
        @Override public void close() throws InterruptedException {
            release();
            running.join(10_000);
        }
    }

    /**
     * Starts an agent on its own thread with the given queue and parks its first model call until
     * {@link ParkedTurn#release()} — so a message can be handed over at a well-defined point while
     * the turn is provably working.
     */
    private ParkedTurn parkedTurn(AiMonitor monitor, UserMessageQueue queue) {
        var callStarted = new CountDownLatch(1);
        var canProceed = new CountDownLatch(1);
        var mockModel = streamMock.buildMock(r -> {
            callStarted.countDown();
            try {
                canProceed.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return ChatResponse.builder().aiMessage(AiMessage.aiMessage("OK")).build();
        });
        var agent = new AiDevAgent(
                new ConfiguredChatModel(LlmConfig.builder().model("mock").build(), mockModel),
                new ToolService());
        agent.setMessageQueue(queue);
        var running = new Thread(() -> agent.call("start", monitor));
        running.start();
        return new ParkedTurn(agent, running, callStarted, canProceed);
    }

    /** Test clock stepping one minute per read, so queued entries get distinct, fixed HH:mm times. */
    private static final class MinuteSteppingClock extends Clock {
        private final AtomicLong millis =
                new AtomicLong(Instant.parse("2026-09-23T14:32:00Z").toEpochMilli());

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return Instant.ofEpochMilli(millis.get()); }
        @Override public long millis() { return millis.getAndAdd(60_000); }
    }



    /** call() rebuilds systemMessage after compact cleared it. */
    @Test
    void test_call_rebuildsSystemMessageAfterClear() {
        var config = LlmConfig.builder().model("mock").build();
        AtomicInteger callCount = new AtomicInteger();
        var mockModel = streamMock.buildMock(r -> {
            callCount.incrementAndGet();
            return ChatResponse.builder().aiMessage(AiMessage.aiMessage("OK")).build();
        });

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        agent.setStaticContext(List.of(new SimpleContextItem("persistent context")));

        // First call — builds systemMessage
        agent.call("first", monitor -> {});

        // Compact — clears systemMessage (compressor also makes a call);
        // one extra message so memory reaches the R16 guard minimum of 3
        agent.addMessage(AiMessage.from("extra"));
        agent.compact(monitor -> {}, null);

        // Second call — rebuilds systemMessage
        agent.call("second", monitor -> {});

        // 3 calls total: first call + compressor + second call
        assertThat(callCount.get()).isEqualTo(3);
    }

    /**
     * R-CC-8: with no history (0 messages) the auto-gate skips on message count even though the
     * token threshold is exceeded — the MIN guard also catches the pre-turn check (R-CC-20), so
     * nothing compacts and the system prompt is still built exactly once for the turn.
     */
    @Test
    void systemPromptBuiltOnceWhenAutoCompactSkipsOnMessageCount() {
        var config = LlmConfig.builder().model("mock").autoCompactAfter(100).build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("OK")).build());
        var memory = new ThreadSafeMemory() {
            @Override public int getTotalTokenUsed() { return 101; }
        };
        var agent = new AbstractAgent(
                new ConfiguredChatModel(config, mockModel), new ToolService(), memory) {
            @Override public String getName() { return "test"; }
            @Override public String getSystemPrompt() { return "test"; }
        };
        var renderCount = new AtomicInteger();
        agent.setStaticContext(List.of((ContextItem) () -> {
            renderCount.incrementAndGet();
            return new ContextInput("context", "persistent context");
        }));

        agent.call("test", monitor -> {});

        assertThat(renderCount.get()).isOne();
    }

    /**
     * R-CC-8: exactly MIN_COMPACT_MESSAGES (3) messages with the token threshold exceeded (101 > 100)
     * — the pre-turn gate (R-CC-20) must NOT fire (it needs MORE than 3): no compressor call, no
     * event line, and the fresh message lands in the memory untouched.
     */
    @Test
    void autoGateNeedsMoreThanMinCompactMessages() {
        // GIVEN — exactly 3 messages, token threshold exceeded (101 > 100)
        var config = LlmConfig.builder().model("mock").autoCompactAfter(100).build();
        var callCount = new AtomicInteger();
        var mockModel = streamMock.buildMock(r -> {
            callCount.incrementAndGet();
            return ChatResponse.builder().aiMessage(AiMessage.aiMessage("OK")).build();
        });
        var memory = new ThreadSafeMemory() {
            @Override public int getTotalTokenUsed() { return 101; }
        };
        memory.add(UserMessage.from("m1"));
        memory.add(AiMessage.from("m2"));
        memory.add(AiMessage.from("m3"));
        var agent = new AbstractAgent(
                new ConfiguredChatModel(config, mockModel), new ToolService(), memory) {
            @Override public String getName() { return "test"; }
            @Override public String getSystemPrompt() { return "test"; }
        };
        var toolLines = new ArrayList<String>();

        // WHEN — one turn
        agent.call("test", new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage m) { if (m.role() == Type.TOOL) toolLines.add(m.message()); }
            @Override public void onTool(String message) { toolLines.add(message); }
        });

        // THEN — the pre-turn gate did not fire (3 is not > 3): only the turn's LLM call …
        assertThat(callCount.get()).isEqualTo(1);
        // AND — no compact line of any kind (gate did not fire) …
        assertThat(toolLines).noneMatch(l -> l.contains(CompactFeedback.START_PREFIX)
                || l.contains(CompactFeedback.END_MARKER));
        // AND — the fresh message and the full history are untouched in the memory
        assertThat(agent.hasUserText("test")).isTrue();
        assertThat(memory.size()).isEqualTo(5); // 3 seeded + the fresh message + the turn's AI response
    }
    /**
     * R-CIB-1: autoCompactAfter <= 0 means "off" — even with more than MIN_COMPACT_MESSAGES and
     * the token threshold exceeded (101 > 0), the pre-turn gate (R-CC-20) must NOT fire: no
     * compressor call, no event line, and the fresh message lands in the memory untouched.
     */
    @Test
    void compactWithZeroBudget_gateOff() {
        // GIVEN — 4 messages (> 3), token threshold exceeded, but budget off (0)
        var config = LlmConfig.builder().model("mock").autoCompactAfter(0).build();
        var callCount = new AtomicInteger();
        var mockModel = streamMock.buildMock(r -> {
            callCount.incrementAndGet();
            return ChatResponse.builder().aiMessage(AiMessage.aiMessage("OK")).build();
        });
        var memory = new ThreadSafeMemory() {
            @Override public int getTotalTokenUsed() { return 101; }
        };
        memory.add(UserMessage.from("m1"));
        memory.add(AiMessage.from("m2"));
        memory.add(UserMessage.from("m3"));
        memory.add(AiMessage.from("m4"));
        var agent = new AbstractAgent(
                new ConfiguredChatModel(config, mockModel), new ToolService(), memory) {
            @Override public String getName() { return "test"; }
            @Override public String getSystemPrompt() { return "test"; }
        };
        var toolLines = new ArrayList<String>();

        // WHEN — one turn
        agent.call("test", new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage m) { if (m.role() == Type.TOOL) toolLines.add(m.message()); }
            @Override public void onTool(String message) { toolLines.add(message); }
        });

        // THEN — the pre-turn gate is off (budget <= 0): only the turn's LLM call …
        assertThat(callCount.get()).isEqualTo(1);
        // AND — no compact line of any kind (gate did not fire) …
        assertThat(toolLines).noneMatch(l -> l.contains(CompactFeedback.START_PREFIX)
                || l.contains(CompactFeedback.END_MARKER));
        // AND — the fresh message and the full history are untouched in the memory
        assertThat(agent.hasUserText("test")).isTrue();
        assertThat(memory.size()).isEqualTo(6); // 4 seeded + the fresh message + the turn's AI response
    }


    /** restoreTurnContext skips items already in memory (contains-check). */
    @Test
    void test_restoreTurnContext_skipsDuplicates() {
        // GIVEN
        var config = LlmConfig.builder().model("mock").build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("compressed")).build());

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());

        // Pre-add turn context item to memory (3 messages total — R16 guard minimum)
        String turnContextText = "unique turn context";
        agent.addMessage(UserMessage.from(turnContextText));
        agent.addMessage(AiMessage.from("AI response message"));
        agent.addMessage(UserMessage.from("one more"));

        // Set turn context supplier with the same item
        agent.setTurnContextSupplier(() -> List.of(new SimpleContextItem(turnContextText)));

        // WHEN — compress triggers restoreTurnContext
        agent.compact(monitor -> {}, null);

        // THEN — turn context appears only once (skipped on restore), in the one re-seeded message
        var memory = agent.getMemory().getCopy();
        List<String> userTexts = extractUserTexts(memory);
        assertThat(userTexts).hasSize(1);
        assertThat(userTexts.get(0)).contains("unique turn context");
        // AND the summary rides in that same message behind the marker (R-CC-9)
        assertThat(UserMessages.lastText((UserMessage) memory.get(0)))
                .startsWith(CompactConstants.REINSERT_MARKER)
                .endsWith("compressed");
    }

    /** compressContext restores only turnContextSupplier (no double-restore). */
    @Test
    void test_compressContext_noUserContextRestore() {
        // GIVEN
        var config = LlmConfig.builder().model("mock").build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("compressed summary")).build());

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        agent.addMessage(UserMessage.from("old message"));
        agent.addMessage(AiMessage.from("AI response message"));
        agent.addMessage(UserMessage.from("one more")); // R16 guard minimum of 3

        // Set via turnContextSupplier
        agent.setTurnContextSupplier(() -> List.of(new SimpleContextItem("AGENTS.md: Rule 1 — be concise")));

        // WHEN
        agent.compact(monitor -> {}, null);

        // THEN — memory has ONE message: the shimmed item (via turnContextSupplier) plus the marker
        // block carrying the summary
        var memory = agent.getMemory().getCopy();
        assertThat(memory).hasSize(1);
        List<String> userTexts = extractUserTexts(memory);
        var mergedUserText = userTexts.get(0);
        assertThat(mergedUserText).contains("AGENTS.md: Rule 1 — be concise");
        assertThat(mergedUserText).contains(CompactConstants.REINSERT_MARKER);
        // AND the summary rides behind the marker in the same message (R-CC-9)
        assertThat(UserMessages.lastText((UserMessage) memory.get(0)))
                .startsWith(CompactConstants.REINSERT_MARKER)
                .endsWith("compressed summary");
    }

    /** compressContext skips duplicates in turnContextSupplier (contains-check). */
    @Test
    void test_compressContext_skipsDuplicatesInTurnContext() {
        // GIVEN
        var config = LlmConfig.builder().model("mock").build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("compressed")).build());

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());

        // Pre-add context item to memory (simulating it was already injected);
        // 3 messages total — R16 guard minimum
        String turnContextText = "existing turn context";
        agent.addMessage(UserMessage.from(turnContextText));
        agent.addMessage(AiMessage.from("AI response message"));
        agent.addMessage(UserMessage.from("one more"));

        // Set via turnContextSupplier with the same item
        agent.setTurnContextSupplier(() -> List.of(new SimpleContextItem(turnContextText)));

        // WHEN
        agent.compact(monitor -> {}, null);

        // THEN — context item appears only once (skipped on restore), in the one re-seeded message
        var memory = agent.getMemory().getCopy();
        assertThat(memory).hasSize(1);
        List<String> userTexts = extractUserTexts(memory);
        var mergedText = userTexts.get(0);
        // Count occurrences — should appear exactly once
        assertThat(countOccurrences(mergedText, "existing turn context")).isOne();
        assertThat(mergedText).contains(CompactConstants.REINSERT_MARKER);
        // AND the summary rides behind the marker in the same message (R-CC-9)
        assertThat(UserMessages.lastText((UserMessage) memory.get(0)))
                .startsWith(CompactConstants.REINSERT_MARKER)
                .endsWith("compressed");
    }

    private int countOccurrences(String text, String substring) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(substring, index)) != -1) {
            count++;
            index += substring.length();
        }
        return count;
    }

    /** doCall() injects turn context on Turn 1 (no compact required) and skips duplicates on Turn 2. */
    @Test
    void test_doCall_injectsTurnContextOnFirstTurn_noDuplicatesOnSecond() {
        var config = LlmConfig.builder().model("mock").autoCompactAfter(80000).build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("OK")).build());

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        agent.setTurnContextSupplier(() -> List.of(new SimpleContextItem("turn context item")));

        // WHEN — Turn 1
        agent.call("first", monitor -> {});

        // THEN — Turn 1 injected context into memory
        var memory1 = agent.getMemory().getCopy();
        List<String> userTexts1 = extractUserTexts(memory1);
        assertThat(userTexts1).anyMatch(t -> t.contains("turn context item"));

        // WHEN — Turn 2 (no compact triggered)
        agent.call("second", monitor -> {});

        // THEN — Turn 2 did NOT duplicate the context
        var memory2 = agent.getMemory().getCopy();
        List<String> userTexts2 = extractUserTexts(memory2);
        long contextCount = userTexts2.stream()
                .filter(t -> t.contains("turn context item"))
                .count();
        assertThat(contextCount).isOne();
    }

    @Test
    void test_buildSystemPrompt_reportsLabeledItems() {
        var config = LlmConfig.builder().model("mock").autoCompactAfter(80000).build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("OK")).build());

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        ContextItem labeled = new SimpleContextItem("docs/memory.md", "labeled content");
        ContextItem unlabeled = new SimpleContextItem("unlabeled content");
        agent.setStaticContext(List.of(labeled, unlabeled));

        List<String> toolMessages = new ArrayList<>();
        AiMonitor monitor = new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage m) { if (m.role() == Type.TOOL) toolMessages.add(m.message()); }
            @Override public void onTool(String message) { toolMessages.add(message); }
        };

        // WHEN
        agent.call("test", monitor);

        // THEN — onTool called for labeled item only
        assertThat(toolMessages).contains("📋 Loading docs/memory.md (Dev)");
        assertThat(toolMessages).noneMatch(m -> m.contains("unlabeled"));
    }

    @Test
    void test_restoreTurnContext_reportsLabeledItems() {
        var config = LlmConfig.builder().model("mock").autoCompactAfter(80000).build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("OK")).build());

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        ContextItem labeled = new SimpleContextItem("peon-plan/overview.md", "turn labeled content");
        agent.setTurnContextSupplier(() -> List.of(labeled));

        List<String> toolMessages = new ArrayList<>();
        AiMonitor monitor = new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage m) { if (m.role() == Type.TOOL) toolMessages.add(m.message()); }
            @Override public void onTool(String message) { toolMessages.add(message); }
        };

        // WHEN
        agent.call("test", monitor);

        // THEN — onTool called for labeled turn context item
        assertThat(toolMessages).contains("📋 Loading peon-plan/overview.md");
    }

    /** S1: keyed item — file content change does not re-inject; the key check skips rendering entirely. */
    @Test
    void test_restoreTurnContext_fileContentChange_doesNotReinject() {
        var config = LlmConfig.builder().model("mock").autoCompactAfter(80000).build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("OK")).build());

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());

        AtomicInteger renderCount = new AtomicInteger();
        AtomicReference<String> content = new AtomicReference<>("memory v1");
        ContextItem keyed = new ContextItem() {
            @Override public ContextInput render() {
                renderCount.incrementAndGet();
                return new ContextInput("context: C:/x/memory.md", content.get());
            }
            @Override public String dedupKey() { return TaggedInput.PREFIX + "context: C:/x/memory.md"; }
        };
        agent.setTurnContextSupplier(() -> List.of(keyed));

        // WHEN — Turn 1 injects v1
        agent.call("hi", monitor -> {});

        // THEN — rendered once, v1 in memory
        assertThat(renderCount.get()).isOne();
        assertThat(extractUserTexts(agent.getMemory().getCopy())).anyMatch(t -> t.contains("memory v1"));

        // AND — the file changed to v2
        content.set("memory v2");

        // WHEN — Turn 2 (no compact)
        agent.call("again", monitor -> {});

        // THEN — not re-injected; key was in history so render was never called
        assertThat(renderCount.get()).isOne();
        assertThat(extractUserTexts(agent.getMemory().getCopy())).noneMatch(t -> t.contains("memory v2"));
    }

    /** S2: file context is injected before the user message, with a loading status. */
    @Test
    void test_doCall_injectsFileContextBeforeUserMessage_withStatus() {
        var config = LlmConfig.builder().model("mock").autoCompactAfter(80000).build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("OK")).build());

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        ContextItem keyed = new ContextItem() {
            @Override public ContextInput render() {
                return new ContextInput("context: /proj/docs/memory.md", "memory content");
            }
            @Override public String label() { return "/proj/docs/memory.md"; }
            @Override public String dedupKey() { return TaggedInput.PREFIX + "context: /proj/docs/memory.md"; }
        };
        agent.setTurnContextSupplier(() -> List.of(keyed));

        List<String> toolMessages = new ArrayList<>();
        AiMonitor monitor = new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage m) { if (m.role() == Type.TOOL) toolMessages.add(m.message()); }
            @Override public void onTool(String message) { toolMessages.add(message); }
        };

        // WHEN
        agent.call("hi", monitor);

        // THEN — file content merged into the same user message, BEFORE "hi"
        var userTexts = extractUserTexts(agent.getMemory().getCopy());
        assertThat(userTexts).hasSize(1);
        var text = userTexts.get(0);
        assertThat(text.indexOf("memory content")).isNotNegative().isLessThan(text.indexOf("hi"));
        // AND — loading status reported
        assertThat(toolMessages).contains("📋 Loading /proj/docs/memory.md");
    }

    /** S3: render() = null → nothing injected, no loading status, no exception. */
    @Test
    void test_restoreTurnContext_nullRender_noInjectionNoStatus() {
        var config = LlmConfig.builder().model("mock").autoCompactAfter(80000).build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("OK")).build());

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        ContextItem missing = new ContextItem() {
            @Override public ContextInput render() { return null; }
            @Override public String label() { return "/proj/docs/missing.md"; }
            @Override public String dedupKey() { return TaggedInput.PREFIX + "context: /proj/docs/missing.md"; }
        };
        agent.setTurnContextSupplier(() -> List.of(missing));

        List<String> toolMessages = new ArrayList<>();
        AiMonitor monitor = new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage m) { if (m.role() == Type.TOOL) toolMessages.add(m.message()); }
            @Override public void onTool(String message) { toolMessages.add(message); }
        };

        // WHEN
        agent.call("hi", monitor);

        // THEN — memory holds only the user message, no loading status
        var userTexts = extractUserTexts(agent.getMemory().getCopy());
        assertThat(userTexts).hasSize(1);
        assertThat(userTexts.get(0)).isEqualTo("hi");
        assertThat(toolMessages).noneMatch(m -> m.startsWith("📋 Loading "));
    }

    /** S4: keyed dedup — render is never called when the key is already in history. */
    @Test
    void test_restoreTurnContext_keyedDedup_skipsRenderWhenKeyInHistory() {
        var config = LlmConfig.builder().model("mock").build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("compressed")).build());

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());

        AtomicInteger renderCount = new AtomicInteger();
        ContextItem keyed = new ContextItem() {
            @Override public ContextInput render() {
                renderCount.incrementAndGet();
                return new ContextInput("context: /proj/docs/memory.md", "file content body");
            }
            @Override public String dedupKey() { return TaggedInput.PREFIX + "context: /proj/docs/memory.md"; }
        };

        // Pre-add the block to memory (already injected before)
        agent.addMessage(UserMessage.from(
                new ContextInput("context: /proj/docs/memory.md", "file content body").toString()));
        agent.setTurnContextSupplier(() -> List.of(keyed));

        // WHEN — a turn runs restoreTurnContext without clearing memory
        agent.call("hi", monitor -> {});

        // THEN — render was never called, content appears only once
        assertThat(renderCount.get()).isZero();
        var userTexts = extractUserTexts(agent.getMemory().getCopy());
        assertThat(countOccurrences(userTexts.get(0), "file content body")).isOne();
    }

    /** Header-Dedup (Bugfix 2026-08-16): a Memory message that only mentions the bare path
        (e.g. a Compact message) does NOT dedupe — the exact block start line is missing →
        the item is still injected. */
    @Test
    void test_restoreTurnContext_barePathInHistory_stillInjects() {
        var config = LlmConfig.builder().model("mock").build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("OK")).build());

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());

        AtomicInteger renderCount = new AtomicInteger();
        ContextItem keyed = new ContextItem() {
            @Override public ContextInput render() {
                renderCount.incrementAndGet();
                return new ContextInput("context: C:/x/memory.md", "file content body");
            }
            @Override public String dedupKey() { return TaggedInput.PREFIX + "context: C:/x/memory.md"; }
        };

        // GIVEN — history only mentions the bare path (e.g. a Compact message), no exact header
        agent.addMessage(UserMessage.from("During the previous session we loaded C:/x/memory.md."));
        agent.setTurnContextSupplier(() -> List.of(keyed));

        // WHEN — a turn runs restoreTurnContext
        agent.call("hi", monitor -> {});

        // THEN — the item was injected (render called), content is in memory
        assertThat(renderCount.get()).isOne();
        assertThat(extractUserTexts(agent.getMemory().getCopy()))
                .anyMatch(t -> t.contains("file content body"));

        // AND — second call: the exact block start line is now in history → no re-injection
        agent.call("again", monitor -> {});
        assertThat(renderCount.get()).isOne();
    }

    /** S4: after compact the key is gone from history → the keyed item is re-injected. */
    @Test
    void test_restoreTurnContext_keyedItem_reinjectedAfterCompact() {
        var config = LlmConfig.builder().model("mock").build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("compressed")).build());

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        ContextItem keyed = new ContextItem() {
            @Override public ContextInput render() {
                return new ContextInput("context: /proj/docs/memory.md", "file content body");
            }
            @Override public String dedupKey() { return TaggedInput.PREFIX + "context: /proj/docs/memory.md"; }
        };
        agent.setTurnContextSupplier(() -> List.of(keyed));

        // GIVEN — first call injected the file
        agent.call("hi", monitor -> {});

        // AND — one more message so memory reaches the R16 guard minimum of 3
        agent.addMessage(AiMessage.from("more"));

        // WHEN — compact clears memory, then restores turn context
        agent.compact(monitor -> {}, null);

        // THEN — file content is back in memory
        assertThat(extractUserTexts(agent.getMemory().getCopy()))
                .anyMatch(t -> t.contains("file content body"));
    }

    /** S4: project switch — old key in history, item now returns a new key → re-injected. */
    @Test
    void test_restoreTurnContext_keyedItem_reinjectedOnProjectSwitch() {
        var config = LlmConfig.builder().model("mock").autoCompactAfter(80000).build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("OK")).build());

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        AtomicReference<String> key = new AtomicReference<>("/projA/docs/memory.md");
        ContextItem keyed = new ContextItem() {
            @Override public ContextInput render() {
                return new ContextInput("context: " + key.get(), "file content body");
            }
            @Override public String dedupKey() { return TaggedInput.PREFIX + "context: " + key.get(); }
        };
        agent.setTurnContextSupplier(() -> List.of(keyed));

        // GIVEN — first call injected the file from project A
        agent.call("hi", monitor -> {});

        // AND — the project switched
        key.set("/projB/docs/memory.md");

        // WHEN — next call
        agent.call("again", monitor -> {});

        // THEN — the new project's file was injected
        assertThat(extractUserTexts(agent.getMemory().getCopy()))
                .anyMatch(t -> t.contains("/projB/docs/memory.md"));
    }

    /** restoreTurnContext does NOT fire onTool for unlabeled items (SimpleContextItem). */
    @Test
    void test_restoreTurnContext_silentForUnlabeledItems() {
        var config = LlmConfig.builder().model("mock").autoCompactAfter(80000).build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("OK")).build());

        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        agent.setTurnContextSupplier(() -> List.of(new SimpleContextItem("silent content")));

        List<String> toolMessages = new ArrayList<>();
        AiMonitor monitor = new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage m) { if (m.role() == Type.TOOL) toolMessages.add(m.message()); }
            @Override public void onTool(String message) { toolMessages.add(message); }
        };

        // WHEN
        agent.call("test", monitor);

        // THEN — no onTool calls for unlabeled items
        assertThat(toolMessages).noneMatch(m -> m.startsWith("📋 Loading "));
    }

    // R-TR-3
    @Test
    void test_renderTurnContext_injectsExactBlock_noKeyPrefix() {
        // GIVEN — a keyed item; the old format prefixed the bare key line before the block
        var config = LlmConfig.builder().model("mock").autoCompactAfter(80000).build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("OK")).build());
        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        var block = new ContextInput("context: /proj/docs/memory.md", "memory content");
        ContextItem keyed = new ContextItem() {
            @Override public ContextInput render() { return block; }
            @Override public String dedupKey() { return TaggedInput.PREFIX + "context: /proj/docs/memory.md"; }
        };
        agent.setTurnContextSupplier(() -> List.of(keyed));

        // WHEN
        agent.call("hi", monitor -> {});

        // THEN — the merged user message LEADS with exactly the block: no key prefix line
        var userTexts = extractUserTexts(agent.getMemory().getCopy());
        assertThat(userTexts).hasSize(1);
        assertThat(userTexts.get(0)).startsWith(block.toString());
        assertThat(userTexts.get(0).lines().toList()).doesNotContain("/proj/docs/memory.md");
    }

    // R-TR-3
    @Test
    void test_renderTurnContext_pureBlockIsReinjectableOnlyAfterCompact() {
        // GIVEN — a keyed item; the block start line in history is the only dedup signal
        var config = LlmConfig.builder().model("mock").build();
        var mockModel = streamMock.buildMock(r -> ChatResponse.builder()
                .aiMessage(AiMessage.aiMessage("OK")).build());
        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        AtomicInteger renderCount = new AtomicInteger();
        ContextItem keyed = new ContextItem() {
            @Override public ContextInput render() {
                renderCount.incrementAndGet();
                return new ContextInput("context: /proj/docs/memory.md", "memory content");
            }
            @Override public String dedupKey() { return TaggedInput.PREFIX + "context: /proj/docs/memory.md"; }
        };
        agent.setTurnContextSupplier(() -> List.of(keyed));

        // WHEN — Turn 1 injects the pure block
        agent.call("hi", monitor -> {});
        assertThat(renderCount.get()).isOne();

        // AND — Turn 2 (no compact): the start line is in history → skipped
        agent.call("again", monitor -> {});
        assertThat(renderCount.get()).isOne();

        // AND — one more message so memory reaches the R16 guard minimum of 3
        agent.addMessage(AiMessage.from("more"));

        // WHEN — compact clears memory; restore re-injects the block
        agent.compact(monitor -> {}, null);

        // THEN — rendered again after compact, content is back
        assertThat(renderCount.get()).isEqualTo(2);
        assertThat(extractUserTexts(agent.getMemory().getCopy()))
                .anyMatch(t -> t.contains("memory content"));
    }

    // R-TR-6
    @Test
    void test_buildSystemPrompt_containsInfoExactlyOnce() {
        // GIVEN — agent with a labeled static context item
        var config = LlmConfig.builder().model("mock").autoCompactAfter(80000).build();
        List<List<ChatMessage>> sent = new ArrayList<>();
        var mockModel = streamMock.buildMock(r -> {
            sent.add(new ArrayList<>(r.messages()));
            return ChatResponse.builder().aiMessage(AiMessage.aiMessage("OK")).build();
        });
        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        agent.setStaticContext(List.of(new SimpleContextItem("Static env info", "env body text")));

        // WHEN
        agent.call("test", monitor -> {});

        // THEN — INFO exactly once; the static item renders body-only (no block header of its own)
        var prompt = systemMessageOf(sent.get(0));
        assertThat(countOccurrences(prompt, TaggedInput.INFO)).isOne();
        assertThat(prompt).contains("env body text");
        assertThat(prompt).doesNotContain(TaggedInput.PREFIX + "context: Static env info");
    }

    // R-TR-6
    @Test
    void test_buildSystemPrompt_infoSurvivesCompactRebuild() {
        // GIVEN — agent with a static context item; a turn builds the cached prompt
        var config = LlmConfig.builder().model("mock").build();
        List<List<ChatMessage>> sent = new ArrayList<>();
        var mockModel = streamMock.buildMock(r -> {
            sent.add(new ArrayList<>(r.messages()));
            return ChatResponse.builder().aiMessage(AiMessage.aiMessage("compressed")).build();
        });
        var agent = new AiDevAgent(new ConfiguredChatModel(config, mockModel), new ToolService());
        agent.setStaticContext(List.of(new SimpleContextItem("Static env info", "env body text")));

        agent.call("first", monitor -> {});

        // AND — one more message so memory reaches the R16 guard minimum of 3
        agent.addMessage(AiMessage.from("more"));

        // WHEN — compact clears the cached prompt; the next call rebuilds it
        agent.compact(monitor -> {}, null);
        agent.call("second", monitor -> {});

        // THEN — the rebuilt prompt carries INFO exactly once again
        var prompt = systemMessageOf(sent.get(sent.size() - 1));
        assertThat(countOccurrences(prompt, TaggedInput.INFO)).isOne();

    }
}
