package org.sterl.llmpeon.plan;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.shared.AiMonitor.AiFileUpdate;
import org.sterl.llmpeon.tool.model.SimpleMessage;

import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolSpecifications;

class ProjectPlanToolTest {
    @TempDir Path root;
    private ProjectPlanTool tool() {
        return new ProjectPlanTool(new PlanFiles(() -> root, PlanFilesTest.CLOCK, PlanListener.NONE));
    }

    // UC-PLN-1
    @Test
    void writesReportTheActualContentChange() {
        var updates = new ArrayList<AiFileUpdate>();
        var tool = new ProjectPlanTool(new PlanFiles(() -> root, PlanFilesTest.CLOCK, PlanListener.NONE)) {
            { monitor = new AiMonitor() {
                @Override public void onChatResponse(SimpleMessage message) {}
                @Override public void onFileUpdate(AiFileUpdate update) { updates.add(update); }
            }; }
        };
        tool.planSave("# Plan A");
        tool.planUpdate("Plan A", "Plan B");
        assertThat(updates).containsExactly(new AiFileUpdate(PlanFiles.ACTIVE_PLAN, "", "# Plan A"),
                new AiFileUpdate(PlanFiles.ACTIVE_PLAN, "# Plan A", "# Plan B"));
    }

    // UC-PLN-1
    @Test
    void anOldOverviewFileIsNeverRead() throws Exception {
        var old = root.resolve("peon-plan/overview.md");
        Files.createDirectories(old.getParent());
        Files.writeString(old, "# Old");
        assertThat(tool().planRead()).isEqualTo(ProjectPlanTool.NO_ACTIVE_PLAN);
    }

    @Test
    void archivingWithoutAPlanAnswersAndTouchesNothing() {
        var tool = tool();
        assertThat(tool.planImplemented()).isEqualTo(ProjectPlanTool.NO_ACTIVE_PLAN);
        assertThat(tool.planPark()).isEqualTo(ProjectPlanTool.NO_ACTIVE_PLAN);
        assertThat(root.resolve("peon-plan")).doesNotExist();
    }

    // UC-PLN-4
    @Test
    void hasPlanNamesActiveAndParked() throws Exception {
        var tool = tool();
        assertThat(tool.hasPlan()).isEqualTo("No plan exists.");
        tool.planSave("# Plan B");
        var dir = root.resolve("peon-plan/archive");
        Files.createDirectories(dir);
        for (var name : new String[] {"2026-12-04-22-40-parked.md", "2026-12-03-10-00-parked.md",
                "2026-12-04-21-00-done.md", "2026-12-04-22-40-parked-1.md", "not-parked.txt"}) {
            Files.writeString(dir.resolve(name), "# archived");
        }
        assertThat(tool.hasPlan()).isEqualTo("peon-plan/active-plan.md\n"
                + "peon-plan/archive/2026-12-03-10-00-parked.md\n"
                + "peon-plan/archive/2026-12-04-22-40-parked.md\n"
                + "peon-plan/archive/2026-12-04-22-40-parked-1.md");
    }

    @Test
    void exposesExactlySixToolsWithoutAPathParameter() {
        var tool = tool();
        var specs = Arrays.stream(ProjectPlanTool.class.getMethods())
                .filter(method -> method.isAnnotationPresent(Tool.class))
                .map(ToolSpecifications::toolSpecificationFrom).toList();
        assertThat(specs).extracting(spec -> spec.name()).containsExactlyInAnyOrder(
                "planRead", "planSave", "planUpdate", "hasPlan", "planImplemented", "planPark");
        for (var spec : specs) {
            if (spec.parameters() != null) {
                assertThat(spec.parameters().properties().keySet()).isSubsetOf("content", "oldString", "newString");
            }
        }
        assertThat(tool.isEditTool()).isFalse();
    }

}
