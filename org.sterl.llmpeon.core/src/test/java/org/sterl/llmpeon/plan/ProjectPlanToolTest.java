package org.sterl.llmpeon.plan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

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

    /** R-PLN-8: the user channel of the tool — every reason it reports is captured here. */
    private ProjectPlanTool toolReportingTo(List<String> problems) {
        return toolReportingTo(() -> root, problems);
    }

    private ProjectPlanTool toolReportingTo(Supplier<Path> projectRoot, List<String> problems) {
        return new ProjectPlanTool(new PlanFiles(projectRoot, PlanFilesTest.CLOCK, PlanListener.NONE)) {
            { monitor = new AiMonitor() {
                @Override public void onChatResponse(SimpleMessage message) {}
                @Override public void onProblem(String message) { problems.add(message); }
            }; }
        };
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

    // UC-PLN-8
    @Test
    void archivingWithoutAPlanAnswersAndTouchesNothing() {
        var problems = new ArrayList<String>();
        var tool = toolReportingTo(problems);
        assertThat(tool.planImplemented()).isEqualTo(ProjectPlanTool.NO_ACTIVE_PLAN);
        assertThat(tool.planPark()).isEqualTo(ProjectPlanTool.NO_ACTIVE_PLAN);
        // asked to act, found nothing to act on — Jon hears it on the user channel, once per call
        assertThat(problems).containsExactly(ProjectPlanTool.NO_ACTIVE_PLAN, ProjectPlanTool.NO_ACTIVE_PLAN);
        assertThat(root.resolve("peon-plan")).doesNotExist();
    }

    // UC-PLN-8
    @Test
    void unreadablePlanAnswersWithTheReason() throws Exception {
        var planPath = root.resolve("peon-plan/active-plan.md");
        Files.createDirectories(planPath);
        assertThatThrownBy(() -> Files.readString(planPath)).isInstanceOf(IOException.class);
        var problems = new ArrayList<String>();
        var tool = toolReportingTo(problems);

        var answer = tool.planRead();

        assertThat(answer).contains("Cannot read").contains(PlanFiles.ACTIVE_PLAN);
        assertThat(answer).doesNotContain("\tat ").doesNotContain("Tool failed");
        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst()).isSameAs(answer);
    }

    // UC-PLN-8
    @Test
    void noProjectIsAnsweredByEveryTool() {
        var problems = new ArrayList<String>();
        var tool = toolReportingTo(() -> null, problems);
        var cwd = Path.of("peon-plan");
        boolean existed = Files.exists(cwd);
        var calls = 0;
        for (var operation : List.<Supplier<String>>of(tool::planRead, () -> tool.planSave("# Plan"),
                () -> tool.planUpdate("Plan", "new"), tool::hasPlan, tool::planImplemented, tool::planPark)) {
            calls++;
            var answer = operation.get();
            assertThat(answer).as("call " + calls).contains(PlanFiles.NO_PROJECT);
            assertThat(problems).as("call " + calls).hasSize(calls);
            assertThat(problems.getLast()).isSameAs(answer);
        }
        assertThat(Files.exists(cwd)).isEqualTo(existed);
    }

    // UC-PLN-8
    @Test
    void archiveFailureAnswersAndKeepsThePlan() throws Exception {
        var problems = new ArrayList<String>();
        var tool = toolReportingTo(problems);
        tool.planSave("# Plan A");
        var archiveDir = root.resolve(PlanFiles.ARCHIVE_DIR);
        Files.writeString(archiveDir, "x");                       // a file where the archive dir must be
        assertThatThrownBy(() -> Files.createDirectories(archiveDir))
                .isInstanceOf(FileAlreadyExistsException.class);

        var answer = tool.planImplemented();

        assertThat(answer).contains("Cannot archive").contains(PlanFiles.ACTIVE_PLAN)
                .contains(PlanFiles.ARCHIVE_DIR + "/");
        assertThat(Files.readString(root.resolve(PlanFiles.ACTIVE_PLAN))).isEqualTo("# Plan A");
        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst()).isSameAs(answer);

        // same fixture, second throwing branch of the port — also answered, not thrown
        var listing = tool.hasPlan();
        assertThat(listing).contains("Cannot list").contains(PlanFiles.ARCHIVE_DIR);
        assertThat(problems).hasSize(2);
        assertThat(problems.getLast()).isSameAs(listing);
    }

    // UC-PLN-8
    @Test
    void unknownAnchorAnswersAndChangesNothing() throws Exception {
        var problems = new ArrayList<String>();
        var tool = toolReportingTo(problems);
        tool.planSave("# Plan A");
        var planPath = root.resolve(PlanFiles.ACTIVE_PLAN);
        var bytes = Files.readAllBytes(planPath);

        var answer = tool.planUpdate("gibtsnicht", "x");

        assertThat(answer).contains("not found");
        assertThat(answer).doesNotContain("\tat ");
        assertThat(Files.readAllBytes(planPath)).isEqualTo(bytes);
        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst()).isSameAs(answer);
    }

    // UC-PLN-8
    @Test
    void blankContentIsAnsweredAsTheReason() throws Exception {
        var problems = new ArrayList<String>();
        var tool = toolReportingTo(problems);
        tool.planSave("# Plan A");
        var planPath = root.resolve(PlanFiles.ACTIVE_PLAN);
        var bytes = Files.readAllBytes(planPath);

        var answer = tool.planSave("  ");

        assertThat(answer).contains("must not be blank");
        assertThat(Files.readAllBytes(planPath)).isEqualTo(bytes);
        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst()).isSameAs(answer);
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
        // ADR-0014: the answer is read by an agent, so the rows carry the platform separator. The
        // expectation is built from it — a hardcoded "\n" is red on a CRLF build, where it would
        // also glue the rows together for any reader splitting on the platform separator.
        var nl = System.lineSeparator();
        assertThat(tool.hasPlan()).isEqualTo(String.join(nl, "peon-plan/active-plan.md",
                "peon-plan/archive/2026-12-03-10-00-parked.md",
                "peon-plan/archive/2026-12-04-22-40-parked.md",
                "peon-plan/archive/2026-12-04-22-40-parked-1.md"));
        assertThat(tool.hasPlan().split(java.util.regex.Pattern.quote(nl), -1)).hasSize(4);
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
