package org.sterl.llmpeon.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.sterl.llmpeon.StreamMock;
import org.sterl.llmpeon.agent.AiDevAgent;
import org.sterl.llmpeon.ai.AgentModelConfig;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.compact.CompactConstants;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.tool.model.SimpleMessage;
import org.sterl.llmpeon.tool.model.SimpleMessage.Type;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;

/**
 * Evidence for issue #198 (no rule, no fix — proof only): a {@code compactSession} call whose
 * arguments arrived cut off mid-string never reaches the tool. langchain4j maps the arguments BEFORE
 * it invokes the method and fails on the unterminated JSON, so no compact is ever scheduled; the loop
 * reports the failure to the chat and to the model and appends the round normally.
 *
 * <p>Falsifiability: T1 turns red if the loop ever aborts instead of appending a result, if that
 * result reads "Compact scheduled.", or if a future salvage runs the compact (then the memory clears
 * and the summary appears). T3 is the control that keeps T1 honest — the same fixture with a closable
 * object DOES clear, so "no clear" in T1 cannot come from a dead compact path.</p>
 *
 * <p>Two boundaries this test does not prove: {@link StreamMock#buildMock} emits no streaming chunks,
 * so production's chunk-by-chunk handover rendering is untested here; and how the SWT view paints a
 * {@code Type.PROBLEM} line is a plugin question, out of scope for this core evidence.</p>
 */
class ToolServiceTruncatedCompactCallTest {

    /** What the model shows while it calls the tool — the line the chat rendered. */
    private static final String HANDOVER_PROSE = "Handover follows - compacting the session now.";
    private static final String PROSE_MARKER = "Handover follows";
    private static final String SUMMARY = "Summary of the session";
    private static final String PRE_COMPACT_TAIL = "pre-compact tail";

    /** The handover in clear text — what a closable call must leave behind in the memory. */
    private static final String HANDOVER_TEXT =
            "STANDING-RULES - keep \"never widen scope silently\" verbatim, newest first"
            + "\nWHAT: the compactSession call of issue #198 cut off by the answer length limit"
            + "\nNEXT: salvage the raw arguments or let the model retry";
    /** The same text the way the model sends it: escaped quote, escaped newlines. */
    private static final String HANDOVER_JSON_VALUE = HANDOVER_TEXT
            .replace("\"", "\\\"")
            .replace("\n", "\\n");
    /** The same value in a closable object — the control case of T3. */
    private static final String PARSABLE_ARGUMENTS = "{\"handover\":\"" + HANDOVER_JSON_VALUE + "\"}";
    /** The provider answer cut off mid-value: the escaped quote is there, the closing '"' and '}' are not. */
    private static final String TRUNCATED_ARGUMENTS = "{\"handover\":\""
            + HANDOVER_JSON_VALUE.substring(0, HANDOVER_JSON_VALUE.lastIndexOf("\\n"));

    @Test
    @Timeout(10)
    void truncatedHandoverNeverReachesTheToolAndLeavesTheMemoryWhole() {
        var run = runLoop(TRUNCATED_ARGUMENTS);

        // nothing was scheduled and nothing was summarized: the compressor model stayed unused
        assertThat(run.compactCalls()).isZero();
        assertThat(run.request().hasPendingCompact()).isFalse();
        // the history is whole — no clear, no re-inserted handover, no summary
        assertThat(run.memoryTexts()).contains("u1", "a1", "u2", PRE_COMPACT_TAIL);
        assertThat(run.memoryTexts()).noneMatch(text -> text.contains(CompactConstants.REINSERT_MARKER));
        assertThat(run.memoryTexts()).noneMatch(text -> text.contains(SUMMARY));
        // the raw truncated arguments are still in the memory exactly as the model sent them
        assertThat(toolCallArguments(run.memory())).containsExactly(TRUNCATED_ARGUMENTS);
        // one result for the one call, and it names the failure instead of scheduling anything
        assertThat(run.memoryToolResults()).hasSize(1);
        assertThat(run.memoryToolResults().getFirst().text())
                .startsWith(CompactConstants.TOOL_NAME + " failed:")
                .doesNotContain(CompactConstants.COMPACT_SCHEDULED);
        // round 2 reads that very failure; no compact hint was added to the context
        var sentToModel = run.streamMock().getLast(ToolExecutionResultMessage.class).orElseThrow();
        assertThat(sentToModel.text()).startsWith(CompactConstants.TOOL_NAME + " failed:");
        assertThat(run.streamMock().count(ToolService.COMPACT_HINT)).isZero();
        assertThat(run.streamMock().count(ToolExecutionResultMessage.class,
                CompactConstants.COMPACT_SCHEDULED)).isZero();
    }

    @Test
    @Timeout(10)
    void aNeverExecutedCallShowsTheHandoverAsAiLineAndTheFailureAsProblemOnly() {
        var run = runLoop(TRUNCATED_ARGUMENTS);

        // the handover prose reached the chat as an AI line — it is the only one carrying it
        // (the second AI line is round 2's answer, which ends the loop)
        assertThat(run.lines(Type.AI)).filteredOn(line -> line.message().contains(PROSE_MARKER))
                .extracting(SimpleMessage::message).containsExactly(HANDOVER_PROSE);
        assertThat(run.lines(Type.AI)).extracting(SimpleMessage::message).contains("fertig");
        // the failure is visible exactly once, and as a problem — a tool line would read as work done
        assertThat(run.lines(Type.PROBLEM)).hasSize(1);
        assertThat(run.lines(Type.PROBLEM).getFirst().message())
                .contains(CompactConstants.TOOL_NAME + " failed");
        assertThat(run.lines(Type.TOOL)).isEmpty();
        // the loop kept going after the failed call: two model requests, the second one answered "fertig"
        assertThat(run.modelRequestEvents()).isEqualTo(2);
    }

    /**
     * Holds two things: the clear path is alive, so T1's "no clear" cannot come from a dead fixture;
     * and a handover of this length takes over the summary's role, leaving the compressor unused
     * ({@code AgentCompaction.java:112/118}, {@code CompactConstants.HANDOVER_MIN_CHARS}). The tool
     * result "Compact scheduled." is deliberately not asserted — on the success path
     * {@code HandleToolLoopCompactComponent.handleCompactRound:75-88} discards it whenever no further
     * tool call rides along with the compact.
     */
    @Test
    @Timeout(10)
    void theSameCallWithParsableArgumentsClearsTheMemory() {
        var run = runLoop(PARSABLE_ARGUMENTS);

        // the long handover does the compressor's job: compacted without a second model call
        assertThat(run.compactCalls()).isZero();
        assertThat(run.request().hasPendingCompact()).isFalse();
        assertThat(run.memoryTexts()).noneMatch(text -> text.equals("u1") || text.equals("a1"));
        var reinserted = run.memoryTexts().stream()
                .filter(text -> text.startsWith(CompactConstants.REINSERT_MARKER))
                .toList();
        assertThat(reinserted).hasSize(1);
        // separator-normalised: the reseed joins marker and handover with System.lineSeparator()
        assertThat(reinserted.getFirst().replaceAll("\\R", "\n"))
                .isEqualTo(CompactConstants.REINSERT_MARKER + "\n\n" + HANDOVER_TEXT);
    }

    /**
     * One turn of a Dev agent: four fixture messages, then a round-1 answer that carries
     * {@code HANDOVER_PROSE} plus a compactSession call with {@code toolArguments}; round 2 answers
     * "fertig" and ends the loop. {@code autoCompactAfter(0)} switches the R-CC-18 direct compact off,
     * so "the memory stayed whole" can only have the tool call as its cause.
     */
    private Fixture runLoop(String toolArguments) {
        var compactCalls = new AtomicInteger();
        var mainRounds = new AtomicInteger();
        var modelRequestEvents = new AtomicInteger();
        var chatLines = new ArrayList<SimpleMessage>();
        var streamMock = new StreamMock();

        var config = LlmConfig.builder()
                .model("main-model")
                .autoCompactAfter(0)
                .modelConfigs(Map.of(AgentModelConfig.COMPACT,
                        new AgentModelConfig(null, null, "compact-model", null, null, null)))
                .build();
        var chatModel = new ConfiguredChatModel(config, streamMock.buildMock(request -> {
            if ("compact-model".equals(request.modelName())) {
                compactCalls.incrementAndGet();
                return ChatResponse.builder().aiMessage(AiMessage.from(SUMMARY)).build();
            }
            if (mainRounds.incrementAndGet() == 1) {
                return ChatResponse.builder()
                        .aiMessage(AiMessage.builder()
                                .text(HANDOVER_PROSE)
                                .toolExecutionRequests(List.of(ToolExecutionRequest.builder()
                                        .id("1").name(CompactConstants.TOOL_NAME)
                                        .arguments(toolArguments).build()))
                                .build())
                        .tokenUsage(new TokenUsage(260000, 0, 260000))
                        .build();
            }
            return ChatResponse.builder().aiMessage(AiMessage.from("fertig")).build();
        }));

        var toolService = new ToolService();
        var agent = new AiDevAgent(chatModel, toolService);
        var memory = agent.getMemory();
        memory.add(UserMessage.from("u1"));
        memory.add(AiMessage.from("a1"));
        memory.add(UserMessage.from("u2"));
        memory.addResult(ChatResponse.builder()
                .aiMessage(AiMessage.from(PRE_COMPACT_TAIL))
                .tokenUsage(new TokenUsage(260000, 0, 260000))
                .build(), List.of());

        var monitor = new AiMonitor() {
            @Override public void onChatResponse(SimpleMessage message) { chatLines.add(message); }
            @Override public void onChatMessage(int iteration, ChatRequest.Builder request) {
                modelRequestEvents.incrementAndGet();
            }
        };

        var request = ToolLoopRequest.builder()
                .memory(memory)
                .chatModel(chatModel)
                .monitor(monitor)
                .owner(LoopOwner.of(agent, LlmConfig::devAgentConfig))
                .build();
        toolService.executeLoop(request);

        return new Fixture(memory, request, streamMock, compactCalls.get(), List.copyOf(chatLines),
                modelRequestEvents.get());
    }

    /** The arguments of every tool call stored in the memory, in order. */
    private static List<String> toolCallArguments(ThreadSafeMemory memory) {
        return memory.getCopy().stream()
                .filter(AiMessage.class::isInstance).map(AiMessage.class::cast)
                .filter(AiMessage::hasToolExecutionRequests)
                .flatMap(message -> message.toolExecutionRequests().stream())
                .map(ToolExecutionRequest::arguments).toList();
    }

    private record Fixture(ThreadSafeMemory memory, ToolLoopRequest request, StreamMock streamMock,
            int compactCalls, List<SimpleMessage> lines, int modelRequestEvents) {

        List<SimpleMessage> lines(Type type) {
            return lines.stream().filter(line -> line.role() == type).toList();
        }

        List<String> memoryTexts() {
            var texts = new ArrayList<String>();
            for (ChatMessage message : memory.getCopy()) {
                if (message instanceof UserMessage user && user.hasSingleText()) texts.add(user.singleText());
                else if (message instanceof AiMessage ai) texts.add(ai.text());
                else if (message instanceof ToolExecutionResultMessage result) texts.add(result.text());
            }
            return texts;
        }

        List<ToolExecutionResultMessage> memoryToolResults() {
            return memory.getCopy().stream()
                    .filter(ToolExecutionResultMessage.class::isInstance)
                    .map(ToolExecutionResultMessage.class::cast).toList();
        }
    }
}
