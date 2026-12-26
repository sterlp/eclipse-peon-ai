package org.sterl.llmpeon.lane;

import org.sterl.llmpeon.tool.SmartTool;
import org.sterl.llmpeon.tool.ToolLoopRequest;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

/**
 * The tool for lane messages (R-LANE-3): lists registered lanes and sends a text
 * message from the current lane to another. The sender identity and the messages
 * are constructor-bound — they are never LLM parameters.
 *
 * <p>{@link #withToolRequest(ToolLoopRequest)} is a deliberate no‑op: the tool
 * carries no mutable request state and the prompt does not change per turn.</p>
 */
public final class LanesTool implements SmartTool {

    public static final String LIST = "lanesList";
    public static final String SEND = "lanesSend";

    private final String senderId;
    private final String senderLane;
    private final LaneMessages messages;

    public LanesTool(String senderId, String senderLane, LaneMessages messages) {
        this.senderId = senderId;
        this.senderLane = senderLane;
        this.messages = messages;
    }

    @Tool(name = LIST, value = "Lists all registered lanes with their name, doc path and work state")
    public String list() {
        return messages.list();
    }

    @Tool(name = SEND, value = "Sends a text message to another lane. Do not send acknowledgements.")
    public String send(
            @P(name = "lane", description = "The target lane name") String lane,
            @P(name = "text", description = "The message text") String text) {
        return messages.send(senderId, senderLane, lane, text);
    }

    @Override
    public void withToolRequest(ToolLoopRequest request) {
        // deliberate no‑op — no mutable request state needed
    }
}
