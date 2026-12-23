package org.sterl.llmpeon.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;

import org.junit.jupiter.api.Test;
import org.sterl.llmpeon.TestAiAgent;
import org.sterl.llmpeon.agent.model.UserInput;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.model.CompactResult;
import org.sterl.llmpeon.shared.AiMonitor;

import dev.langchain4j.model.chat.response.ChatResponse;

class AiAgentContractTest {

    // UC-ACT-2
    @Test
    void typedMethodsAreMandatory() throws NoSuchMethodException {
        Method typedCall = AiAgent.class.getDeclaredMethod("call", UserInput.class, AiMonitor.class);
        Method typedQueue = AiAgent.class.getDeclaredMethod("queueMessage", UserInput.class);

        assertThat(Modifier.isAbstract(typedCall.getModifiers()))
                .as("call(UserInput, AiMonitor) must be abstract")
                .isTrue();
        assertThat(typedCall.isDefault())
                .as("call(UserInput, AiMonitor) must not have a default")
                .isFalse();

        assertThat(Modifier.isAbstract(typedQueue.getModifiers()))
                .as("queueMessage(UserInput) must be abstract")
                .isTrue();
        assertThat(typedQueue.isDefault())
                .as("queueMessage(UserInput) must not have a default")
                .isFalse();
    }

    // UC-ACT-3
    @Test
    void stringCallDelegatesLosslesslyToTypedCall() {
        var typedCalls = new ArrayList<UserInput>();
        var monitors = new ArrayList<AiMonitor>();
        var stubResponse = ChatResponse.builder().aiMessage(
                dev.langchain4j.data.message.AiMessage.from("OK")).build();
        var monitor = AiMonitor.nullSafety(null);

        // No String override — the interface default must delegate
        TestAiAgent agent = new ContractDouble("stub") {
            @Override public ChatResponse call(UserInput input, AiMonitor m) {
                typedCalls.add(input);
                monitors.add(m);
                return stubResponse;
            }
        };

        for (String text : new String[] { "  Grüß dich\n  ", null }) {
            typedCalls.clear();
            monitors.clear();
            var result = agent.call(text, monitor);
            assertThat(result).isSameAs(stubResponse);
            assertThat(typedCalls).hasSize(1);
            var input = typedCalls.get(0);
            assertThat(input.text()).isEqualTo(text);
            assertThat(input.attachments()).isEmpty();
            assertThat(monitors.get(0)).isSameAs(monitor);
        }
    }

    // UC-ACT-3
    @Test
    void stringQueueDelegatesLosslesslyToTypedQueue() {
        var typedInputs = new ArrayList<UserInput>();
        var queueResult = new boolean[] { true }; // steerable return value

        // No String override — the interface default must delegate
        var delegate = new ContractDouble("stub") {
            @Override public boolean queueMessage(UserInput input) {
                typedInputs.add(input);
                return queueResult[0];
            }
        };
        AiAgent agent = delegate; // force dispatch through the interface default

        assertThat(agent.queueMessage("text")).isTrue();
        assertThat(typedInputs).hasSize(1);
        assertThat(typedInputs.get(0).text()).isEqualTo("text");
        assertThat(typedInputs.get(0).attachments()).isEmpty();

        typedInputs.clear();
        queueResult[0] = false;
        assertThat(agent.queueMessage("text")).isFalse();
        assertThat(typedInputs).hasSize(1);

        typedInputs.clear();
        queueResult[0] = true;
        assertThat(agent.queueMessage((String) null)).isTrue();
        assertThat(typedInputs).hasSize(1);
        assertThat(typedInputs.get(0).text()).isNull();
        assertThat(typedInputs.get(0).attachments()).isEmpty();
    }

    /** Shared base: TestAiAgent without String overrides, ready for recording. */
    private abstract static class ContractDouble extends TestAiAgent {
        ContractDouble(String name) { super(name, new ThreadSafeMemory()); }
        @Override public CompactResult compact(AiMonitor m, @org.jspecify.annotations.Nullable String handover) { return CompactResult.skippedSmall(); }
    }
}
