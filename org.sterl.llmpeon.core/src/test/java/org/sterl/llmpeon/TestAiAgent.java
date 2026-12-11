package org.sterl.llmpeon;

import java.util.List;

import org.sterl.llmpeon.agent.AiAgent;
import org.sterl.llmpeon.agent.model.UserInput;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.tool.component.SmartToolExecutor;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.model.chat.response.ChatResponse;

/** Shared test-only helper for Core tests that need a valid {@link AiAgent} without
 *  a full agent lifecycle. {@link #compact} stays abstract — the four Core doubles
 *  in {@code CompactSessionToolTest} each need a distinct compact behaviour. */
public abstract class TestAiAgent implements AiAgent {

    private final String name;
    private final ThreadSafeMemory memory;

    protected TestAiAgent(String name, ThreadSafeMemory memory) {
        this.name = name;
        this.memory = memory;
    }

    @Override public void addOneTimeOrder(org.sterl.llmpeon.agent.model.ContextInput order) {}
    @Override public String getName() { return name; }
    @Override public String getSystemPrompt() { return "system"; }
    @Override public ChatResponse call(UserInput input, AiMonitor monitor) { return null; }
    @Override public boolean queueMessage(UserInput input) { return false; }
    @Override public ThreadSafeMemory getMemory() { return memory; }
    @Override public void clear() {}
    @Override public boolean isToolActive(SmartToolExecutor exec) { return true; }
    @Override public boolean isMcpToolActive(String toolName) { return true; }
    @Override public int tokenContextUsedInPercent() { return 0; }
    @Override public List<ChatMessage> buildStaticMessages(AiMonitor monitor) { return List.of(); }
}
