package org.sterl.llmpeon.memory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.sterl.llmpeon.AbstractMemoryFileTest;
import org.sterl.llmpeon.shared.ChatMessageUtil;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;

class ThreadSafeMemoryTest extends AbstractMemoryFileTest {

    // UC-WP-173
    @Test
    void canContinueOnlyWithoutATrailingAnswer() {
        var subject = new ThreadSafeMemory();
        assertThat(subject.canContinue(m -> false)).isFalse();

        subject.add(UserMessage.from("request"));
        assertThat(subject.canContinue(m -> false)).isTrue();

        subject.add(AiMessage.from(ToolExecutionRequest.builder().id("1").name("tool").build()));
        subject.add(ToolExecutionResultMessage.from("1", "tool", "result"));
        assertThat(subject.canContinue(m -> false)).isTrue();

        subject.add(AiMessage.from("answer"));
        assertThat(subject.canContinue(m -> false)).isFalse();
    }

    // UC-WP-173
    @Test
    void canContinueSkipsOnlyTrailingNonAnswers() {
        var subject = new ThreadSafeMemory();
        subject.add(UserMessage.from("request"));
        subject.add(AiMessage.from("failure"));
        subject.add(AiMessage.from("failure"));
        var before = subject.getCopy();

        assertThat(subject.canContinue(m -> "failure".equals(m.text()))).isTrue();
        assertThat(subject.canContinue(m -> false)).isFalse();
        assertThat(subject.getCopy()).isEqualTo(before);

        subject.clear();
        subject.add(UserMessage.from("request"));
        subject.add(AiMessage.from("answer"));
        subject.add(AiMessage.from("failure"));
        assertThat(subject.canContinue(m -> "failure".equals(m.text()))).isFalse();
    }

    @Test
    void testExtractLastOf() {
        // GIVEN
        var subject = new ThreadSafeMemory();
        
        subject.add(UserMessage.from("Foo"));
        subject.add(AiMessage.from("bar"));
        subject.add(UserMessage.from("Build Plan"));
        subject.add(AiMessage.from("Your plan"));
        
        // WHEN
        var plan = subject.getLastOf(AiMessage.class);
        
        // THEN
        assertThat(plan.text()).isEqualTo("Your plan");
    }
    
    @Test
    void testJoinUserMessage() {
        // GIVEN
        var subject = new ThreadSafeMemory();
        
        subject.add(AiMessage.from("1"));
        subject.add(UserMessage.from("Foo"));
        subject.add(AiMessage.from("2"));
        subject.add(UserMessage.from("Bar"));
        subject.add(AiMessage.from("3"));
        
        // WHEN
        subject.add(UserMessage.from("U1"));
        subject.add(UserMessage.from("U2"));
        
        // THEN
        assertThat(subject.size()).isEqualTo(6);
        var messages = subject.getCopy();
        // AND
        assertThat(ChatMessageUtil.toString(messages.getLast())).contains("U1", "U2");
        // AND
        assertThat(subject.messageFlow()).isEqualTo("AI->USER->AI->USER->AI->USER");
    }
    
    
    @Test
    void test_trailing_tool_result() {
        // GIVEN
        var subject = new ThreadSafeMemory();
        
        subject.add(UserMessage.from("Foo"));
        subject.add(AiMessage.from(ToolExecutionRequest.builder().id("1").name("foo").build()));
        subject.add(ToolExecutionResultMessage.from("1", "foo", "bar"));
        
        // WHEN
        subject.add(UserMessage.from("U1"));
        
        // THEN
        assertThat(subject.size()).isEqualTo(5);
        var messages = subject.getCopy();
        // AND
        assertThat(ChatMessageUtil.toString(messages.getLast())).contains("U1");
        // AND
        assertThat(subject.messageFlow()).isEqualTo("USER->TOOL_REQUEST->TOOL_EXECUTION_RESULT->AI->USER");
    }

    @Test
    void test_reevaluateTokens_usesActualMemoryEstimate() {
        // GIVEN — a memory whose counter was set from a (stale) provider usage
        var subject = new ThreadSafeMemory();
        subject.add(UserMessage.from("A".repeat(3000)));
        subject.add(AiMessage.from("B".repeat(3000)));
        subject.addResult(ChatResponse.builder()
                .aiMessage(AiMessage.from("C"))
                .tokenUsage(new TokenUsage(9000, 100, 9100))
                .build());
        // R-CC-19
        // counter = provider input + chars/3 estimate of the appended message (forward-looking)
        assertThat(subject.getTotalTokenUsed())
                .isEqualTo(9000 + ChatMessageUtil.estimateTokens(List.of(AiMessage.from("C"))));

        // WHEN
        subject.reevaluateTokens();

        // THEN — the counter is recomputed from the actual memory content
        assertThat(subject.getTotalTokenUsed()).isEqualTo(ChatMessageUtil.estimateTokens(subject.getCopy()));
        assertThat(subject.getTotalTokenUsed()).isLessThan(9100);
    }

    @Test
    void storeReceivesAppendPersistAndClearOperations() {
        // GIVEN
        var store = new RecordingStore();
        var subject = new ThreadSafeMemory(store);

        // WHEN
        subject.add(AiMessage.from("simple"));

        // THEN
        assertThat(store.operations).containsExactly("append:AI");

        // WHEN
        subject.add(UserMessage.from("U1"));
        subject.add(UserMessage.from("U2"));

        // THEN
        assertThat(store.operations).containsExactly("append:AI", "append:USER", "persist:2");

        // WHEN
        var toolResult = ToolExecutionResultMessage.from("1", "tool", "result");
        subject.addResult(ChatResponse.builder().aiMessage(AiMessage.from("answer")).build(), List.of(toolResult));

        // THEN
        assertThat(store.operations).containsExactly(
                "append:AI", "append:USER", "persist:2", "appendList:2");

        // WHEN
        subject.clear();

        // THEN
        assertThat(store.operations).endsWith("clear");
    }

    @Test
    void replaceAllRestoresExactMessageListWithoutMerge() {
        // GIVEN
        var subject = new ThreadSafeMemory();
        var messages = List.<ChatMessage>of(UserMessage.from("U1"), UserMessage.from("U2"));

        // WHEN
        subject.replaceAll(messages);

        // THEN
        assertThat(subject.getCopy()).hasSize(2);
        assertThat(ChatMessageUtil.toString(subject.get(0))).contains("U1");
        assertThat(ChatMessageUtil.toString(subject.get(1))).contains("U2");
        assertThat(subject.messageFlow()).isEqualTo("USER->USER");
    }

    @Test
    void constructorEstimatesTokenCountFromLoadedMessages() {
        // GIVEN
        var store = new RecordingStoreWithMessages();
        var messages = List.<ChatMessage>of(
                UserMessage.from("A".repeat(5000)),
                AiMessage.from("B".repeat(5000)),
                UserMessage.from("C".repeat(5000)),
                AiMessage.from("D".repeat(5000)),
                UserMessage.from("E".repeat(5000))
        );
        store.setMessages(messages);

        // WHEN
        var subject = new ThreadSafeMemory(store);

        // THEN — estimateTokens = chars/3 (≈25000/3 ≈ 8333 + Overhead → 8343)
        assertThat(subject.getTotalTokenUsed()).isGreaterThan(0).isBetween(8300, 8400);
    }

    private static class RecordingStore extends FileAgentHistoryStore {
        final List<String> operations = new ArrayList<>();

        RecordingStore() {
            super(tmp);
        }

        @Override
        public void append(ChatMessage message) {
            operations.add("append:" + message.type().name());
        }

        @Override
        public void append(List<ChatMessage> messages) {
            operations.add("appendList:" + messages.size());
        }

        @Override
        public void persist(List<ChatMessage> snapshot) {
            operations.add("persist:" + snapshot.size());
        }

        @Override
        public void clear() {
            operations.add("clear");
        }
    }

    private static class RecordingStoreWithMessages extends FileAgentHistoryStore {
        private List<ChatMessage> loadedMessages = List.of();

        RecordingStoreWithMessages() {
            super(tmp);
        }

        void setMessages(List<ChatMessage> messages) {
            this.loadedMessages = messages;
        }

        @Override
        public List<ChatMessage> load() {
            return loadedMessages;
        }
    }
}
