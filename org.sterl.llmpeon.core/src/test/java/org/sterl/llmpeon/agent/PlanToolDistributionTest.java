package org.sterl.llmpeon.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.plan.PlanFiles;
import org.sterl.llmpeon.plan.PlanListener;
import org.sterl.llmpeon.plan.ProjectPlanTool;
import org.sterl.llmpeon.poagent.AiPoAgent;
import org.sterl.llmpeon.prompt.model.SimplePromptFile;
import org.sterl.llmpeon.tool.ToolService;
import org.sterl.llmpeon.tool.component.SmartToolExecutor;
import org.sterl.llmpeon.tool.tools.AbstractTool;
import org.sterl.llmpeon.tool.tools.SearchAgentTool;

import dev.langchain4j.agent.tool.Tool;

class PlanToolDistributionTest {

    @TempDir
    Path root;

    @Test
    void everyRoleHoldsExactlyItsPlanTools() {
        var service = new ToolService(false);
        service.addTool(new ProjectPlanTool(new PlanFiles(() -> root, Clock.systemUTC(), PlanListener.NONE)));
        service.addTool(new HarmlessTool());
        var model = new ConfiguredChatModel(LlmConfig.builder()
                .model("test").url("http://localhost:0").build());
        var team = List.of("planRead", "planSave", "planUpdate");
        var agents = List.of(new AiPlanAgent(model, service), new AiDevAgent(model, service),
                new AiReviewAgent(model, service),
                new CustomAgent(new SimplePromptFile(Map.of(), "Custom", null), model, service));
        for (var agent : agents) {
            assertDistribution(service, agent.getName(), agent::isToolActive,
                    agent.resolveActiveTools(null), team);
        }
        var jon = new AiPoAgent(model, service);
        assertDistribution(service, jon.getName(), jon::isToolActive, jon.resolveActiveTools(null),
                List.of("hasPlan", "planImplemented", "planPark", "planRead"));
        var search = new SearchAgentTool(service);
        assertDistribution(service, "Search", search.getFilter(), search.resolveActiveTools(null), List.of());
    }

    private static void assertDistribution(ToolService service, String role,
            Predicate<SmartToolExecutor> runtimeFilter, List<String> preview, List<String> expected) {
        var runtime = service.getExecutors().stream().filter(runtimeFilter)
                .map(e -> e.getSpec().name()).sorted().toList();
        var allExpected = java.util.stream.Stream.concat(expected.stream(), java.util.stream.Stream.of("harmless"))
                .sorted().toList();
        assertThat(runtime).as("%s runtime", role).isEqualTo(allExpected);
        assertThat(preview).as("%s preview", role).isEqualTo(allExpected);
    }

    public static class HarmlessTool extends AbstractTool {
        @Tool(name = "harmless", value = "Harmless read-only control tool")
        public String harmless() {
            return "ok";
        }
    }
}
