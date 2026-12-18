package org.sterl.llmpeon.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.sterl.llmpeon.model.CompactResult;
import org.sterl.llmpeon.tool.model.SimpleMessage;
import org.sterl.llmpeon.tool.model.SimpleMessage.Type;

import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;

class AssignmentMonitorTest {
    @Test
    void forwardsEveryCallbackAndCountsOnlyItsOwn() {
        var outer = mock(AiMonitor.class);
        var monitor = new AssignmentMonitor(outer);
        var usage = new TokenUsage(80000, 3000);
        var message = new SimpleMessage(Type.TOOL, "result");
        var request = ChatRequest.builder();
        var response = mock(ChatResponse.class);
        var chunk = mock(OnPartialAiResponse.class);
        var update = new AiMonitor.AiFileUpdate("file", "old", "new");
        var compact = CompactResult.compacted(null, "summary");
        when(outer.isCanceled()).thenReturn(true);
        when(outer.unwrap(TokenStats.class)).thenReturn(new TokenStats(500000, 0, 0, 0));
        monitor.onTokenUsage(usage);
        monitor.onCompactCompleted("Dev", compact);
        monitor.onChatResponse(message);
        monitor.onStreamingChunk(chunk);
        monitor.onTool("tool");
        monitor.onProblem("problem");
        monitor.onFileUpdate(update);
        monitor.onCallStart("start");
        monitor.onChatMessage(1, request);
        monitor.onCallCompleted(response, Duration.ZERO);
        assertThat(monitor.isCanceled()).isTrue();
        assertThat(monitor.unwrap(TokenStats.class).getSent()).isEqualTo(500000);
        assertThat(monitor.tokens().getSent()).isEqualTo(80000);
        verify(outer).onTokenUsage(usage);
        verify(outer).onCompactCompleted("Dev", compact);
        verify(outer).onChatResponse(message);
        verify(outer).onStreamingChunk(chunk);
        verify(outer).onTool("tool");
        verify(outer).onProblem("problem");
        verify(outer).onFileUpdate(update);
        verify(outer).onCallStart("start");
        verify(outer).onChatMessage(1, request);
        verify(outer).onCallCompleted(response, Duration.ZERO);
    }

    @Test
    void countsOnlyCompactedCompacts() {
        var monitor = new AssignmentMonitor(null);
        monitor.onCompactCompleted("Dev", CompactResult.compacted(null, "first"));
        monitor.onCompactCompleted("Dev", CompactResult.failedEmpty(null, "empty"));
        monitor.onCompactCompleted("Dev", CompactResult.compacted(null, "second"));
        assertThat(monitor.compacts()).isEqualTo(2);
    }
}
