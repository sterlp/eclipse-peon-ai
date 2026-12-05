package org.sterl.llmpeon.plan;

import java.util.ArrayList;
import java.util.Set;
import java.util.function.Predicate;

import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.shared.AiMonitor.AiFileUpdate;
import org.sterl.llmpeon.tool.component.SmartToolExecutor;
import org.sterl.llmpeon.tool.tools.AbstractTool;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

public class ProjectPlanTool extends AbstractTool {
    public static final String PLAN_READ = "planRead", PLAN_SAVE = "planSave", PLAN_UPDATE = "planUpdate",
            HAS_PLAN = "hasPlan", PLAN_IMPLEMENTED = "planImplemented", PLAN_PARK = "planPark";
    public static final String NO_ACTIVE_PLAN = "No active plan exists.";
    private final PlanFiles files;

    public ProjectPlanTool(PlanFiles files) { this.files = files; }

    public AiMonitor getMonitor() { return monitor; }

    public static Predicate<SmartToolExecutor> forTeam() {
        return forNames(Set.of(PLAN_READ, PLAN_SAVE, PLAN_UPDATE));
    }

    public static Predicate<SmartToolExecutor> forJon() {
        return forNames(Set.of(PLAN_READ, HAS_PLAN, PLAN_IMPLEMENTED, PLAN_PARK));
    }

    private static Predicate<SmartToolExecutor> forNames(Set<String> names) {
        return executor -> !(executor.getTool() instanceof ProjectPlanTool) || names.contains(executor.getSpec().name());
    }

    @Tool(name = PLAN_READ, value = "Read the raw content of the active plan, or report that none exists.")
    public String planRead() { return files.active().orElse(NO_ACTIVE_PLAN); }

    @Tool(name = PLAN_SAVE, value = "Save or overwrite the active plan. Content must not be blank.")
    public String planSave(@P(name = "content") String content) {
        var oldContent = files.active().orElse("");
        var path = files.save(content);
        monitor.onFileUpdate(new AiFileUpdate(path, oldContent, content));
        return "Saved " + path;
    }

    @Tool(name = PLAN_UPDATE, value = "Replace exact text in the active plan. All occurrences are replaced; an unknown anchor is rejected.")
    public String planUpdate(@P(name = "oldString") String oldString,
            @P(name = "newString", required = false) String newString) {
        var oldContent = files.active().orElse("");
        var path = files.update(oldString, newString);
        monitor.onFileUpdate(new AiFileUpdate(path, oldContent, files.active().orElseThrow()));
        return "Updated " + path;
    }

    @Tool(name = HAS_PLAN, value = "Report the active plan and parked plan paths, oldest parked plan first. Does not return content.")
    public String hasPlan() {
        var paths = new ArrayList<String>();
        if (files.active().isPresent()) paths.add(PlanFiles.ACTIVE_PLAN);
        paths.addAll(files.parked());
        return paths.isEmpty() ? "No plan exists." : String.join("\n", paths);
    }

    @Tool(name = PLAN_IMPLEMENTED, value = "Archive the completed active plan. Call only after implementation has been accepted.")
    public String planImplemented() {
        return files.archive(PlanFiles.Kind.DONE).map(path -> "Archived to " + path).orElse(NO_ACTIVE_PLAN);
    }

    @Tool(name = PLAN_PARK, value = "Archive the active plan as parked for later resumption.")
    public String planPark() {
        return files.archive(PlanFiles.Kind.PARKED).map(path -> "Archived to " + path).orElse(NO_ACTIVE_PLAN);
    }
}
