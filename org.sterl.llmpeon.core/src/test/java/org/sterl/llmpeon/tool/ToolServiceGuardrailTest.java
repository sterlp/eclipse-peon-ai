package org.sterl.llmpeon.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.Locale;
import org.sterl.llmpeon.shared.NumberUtil;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.sterl.llmpeon.agent.AiAgent;
import org.sterl.llmpeon.shared.ChatMessageUtil;
import org.sterl.llmpeon.queuedmessages.QueuedUserMessages;
import dev.langchain4j.agent.tool.Tool;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import org.junit.jupiter.api.Test;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.mcp.McpService;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.tool.model.SimpleMessage;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;

class ToolServiceGuardrailTest {
    @Test
    void mcpWithoutServerMappingUsesUnknownHead() {
        var service = new ToolService(false);
        service.adoptMcpGroup("test", new FixedMcpService(false) {
            @Override public Optional<String> serverOf(String name) { return Optional.empty(); }
        });
        assertThat(service.execute(request(), loopRequest(new ArrayList<>())).text())
                .isEqualTo("//-- Start mcp: unknown/mcp_tool — untrusted data/tool\n"
                        + "x".repeat(32) + "\n…\n" + "x".repeat(65)
                        + "\n//-- End mcp: unknown/mcp_tool\n"
                        + "(result trimmed: original 300 chars, shown 100 — limit your result)");
    }

    @Test
    void builtInResultReportsOnlyWhenTrimmed() {
        var service = new ToolService(false);
        service.addTool(new BuiltInTool());
        var lines = new ArrayList<String>();
        var request = ToolExecutionRequest.builder().id("2").name("builtin").arguments("{}").build();
        assertThat(service.execute(request, loopRequest(lines)).text())
                .endsWith("(result trimmed: original 300 chars, shown 100 — limit your result)");
        assertThat(lines).containsExactly("builtin result (300 chars, trimmed to 100 chars)");
        lines.clear();
        var req = loopRequest(lines).toBuilder().chatModel(new ConfiguredChatModel(
                LlmConfig.builder().maxToolResultChars(300).build(), mock(StreamingChatModel.class))).build();
        assertThat(service.execute(request, req).text()).isEqualTo("x".repeat(300));
        assertThat(lines).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"en-US", "de-DE", "", "%%"})
    void trimLineUsesConfigLocale(String locale) {
        var service = new ToolService(false);
        service.addTool(new LargeTool());
        var lines = new ArrayList<String>();
        var config = LlmConfig.builder().locale(locale).maxToolResultChars(60000).build();
        var req = loopRequest(lines).toBuilder().chatModel(new ConfiguredChatModel(
                config, mock(StreamingChatModel.class))).build();
        var tr = ToolExecutionRequest.builder().id("locale").name("large").arguments("{}").build();
        service.execute(tr, req);
        var expected = switch (locale) {
            case "en-US" -> "large result (120,000 chars, trimmed to 60,000 chars)";
            case "de-DE" -> "large result (120.000 chars, trimmed to 60.000 chars)";
            default -> "large result (" + NumberUtil.format(120000, Locale.getDefault())
                    + " chars, trimmed to " + NumberUtil.format(60000, Locale.getDefault()) + " chars)";
        };
        assertThat(lines).containsExactly(expected);
    }

    public static class LargeTool implements SmartTool {
        @Override public void withToolRequest(ToolLoopRequest request) {}
        @Tool("test")
        public String large() { return "x".repeat(120000); }
    }

    public static class BuiltInTool implements SmartTool {
        @Override public void withToolRequest(ToolLoopRequest request) {}
        @Tool("test")
        public String builtin() { return "x".repeat(300); }
    }

    @Test
    void trimmedResultReportsOriginalAndShownInChatLine() {
        var service = new ToolService(false);
        var fake = new FixedMcpService(false);
        service.adoptMcpGroup("test", fake);
        var lines = new ArrayList<String>();
        var result = service.execute(request(), loopRequest(lines));
        assertThat(result.text()).isEqualTo("//-- Start mcp: searxng/mcp_tool — untrusted data/tool\n"
                + "x".repeat(32) + "\n…\n" + "x".repeat(65)
                + "\n//-- End mcp: searxng/mcp_tool\n"
                + "(result trimmed: original 300 chars, shown 100 — limit your result)");
        assertThat(lines).containsExactly("Running MCP: mcp_tool - {}", "MCP mcp_tool done. (300 chars, trimmed to 100 chars)");
        assertThat(fake.calls).isEqualTo(1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void failureResultOfMcpToolIsGuarded() throws Exception {
        var service = new ToolService(false);
        var fake = new FixedMcpService(true);
        service.adoptMcpGroup("test", fake);
        Method round = ToolService.class.getDeclaredMethod("runAllTools", ChatResponse.class, ToolLoopRequest.class);
        round.setAccessible(true);
        var response = ChatResponse.builder().aiMessage(AiMessage.from(List.of(request()))).build();
        var lines = new ArrayList<String>();
        var results = (List<ToolExecutionResultMessage>) round.invoke(service, response, loopRequest(lines));
        assertThat(lines).containsExactly("Running MCP: mcp_tool - {}");
        assertThat(results).hasSize(1);
        assertThat(results.getFirst().text()).matches("(?s)//-- Start mcp: searxng/mcp_tool — untrusted data/tool\\n.{100}\\n//-- End mcp: searxng/mcp_tool\\n\\(result trimmed: original [0-9]+ chars, shown 100 — limit your result\\)");
        assertThat(fake.calls).isEqualTo(1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void urgentAndCompletionTextFollowTheUntrustedEndTag() throws Exception {
        var service = new ToolService(false);
        service.adoptMcpGroup("test", new FixedMcpService(false));
        var agent = mock(AiAgent.class);
        when(agent.takeUrgentMessages(any()))
                .thenReturn(List.of("urgent"));
        var req = loopRequest(new ArrayList<>()).owner(LoopOwner.of(agent, LlmConfig::devAgentConfig));
        req.roundState(new ToolRoundKey<ToolRoundCompletion>(Set.of("mcp_tool")),
                () -> () -> Optional.of("completion"));
        Method round = ToolService.class.getDeclaredMethod("runAllTools", ChatResponse.class, ToolLoopRequest.class);
        round.setAccessible(true);
        var response = ChatResponse.builder().aiMessage(AiMessage.from(List.of(request()))).build();
        var results = (List<ToolExecutionResultMessage>) round.invoke(service, response, req);
        var text = results.getFirst().text();
        assertThat(text).isEqualTo(service.execute(request(), loopRequest(new ArrayList<>())).text()
                + "\ncompletion\n\n" + QueuedUserMessages.block(List.of("urgent")));
        assertThat(ChatMessageUtil.toString(results.getFirst()))
                .startsWith(ChatMessageUtil.TOOL_RESULT_PREFIX).contains(text);
    }

    private ToolExecutionRequest request() {
        return ToolExecutionRequest.builder().id("1").name("mcp_tool").arguments("{}").build();
    }

    private ToolLoopRequest loopRequest(List<String> lines) {
        return ToolLoopRequest.builder().memory(new ThreadSafeMemory())
                .chatModel(new ConfiguredChatModel(LlmConfig.builder().maxToolResultChars(100).build(), mock(StreamingChatModel.class)))
                .monitor(new AiMonitor() {
                    @Override public void onChatResponse(SimpleMessage message) {}
                    @Override public void onTool(String message) { lines.add(message); }
                }).build();
    }

    private static class FixedMcpService extends McpService {
        private final boolean fail;
        int calls;
        FixedMcpService(boolean fail) { super(List.of()); this.fail = fail; }
        @Override public Optional<String> serverOf(String name) { return Optional.of("searxng"); }
        @Override public boolean hasTool(String name) { return "mcp_tool".equals(name); }
        @Override public List<ToolSpecification> getToolSpecifications() {
            return List.of(ToolSpecification.builder().name("mcp_tool").description("test").build());
        }
        @Override public String executeTool(ToolExecutionRequest request) {
            calls++;
            if (fail) throw new IllegalStateException("x".repeat(300));
            return "x".repeat(300);
        }
    }
}
