package org.sterl.llmpeon.plan;

import java.util.ArrayList;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.sterl.llmpeon.exception.ExceptionUtil;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.shared.AiMonitor.AiFileUpdate;
import org.sterl.llmpeon.shared.StringUtil;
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
    public String planRead() { return answer(() -> files.active().orElse(NO_ACTIVE_PLAN)); }

    @Tool(name = PLAN_SAVE, value = "Save or overwrite the active plan. Content must not be blank.")
    public String planSave(@P(name = "content") String content) {
        return answer(() -> {
            var oldContent = files.active().orElse("");
            var path = files.save(content);
            monitor.onFileUpdate(new AiFileUpdate(path, oldContent, content));
            return "Saved " + path;
        });
    }

    @Tool(name = PLAN_UPDATE, value = "Replace exact text in the active plan. All occurrences are replaced; an unknown anchor is rejected.")
    public String planUpdate(@P(name = "oldString") String oldString,
            @P(name = "newString", required = false) String newString) {
        return answer(() -> {
            var oldContent = files.active().orElse("");
            var path = files.update(oldString, newString);
            monitor.onFileUpdate(new AiFileUpdate(path, oldContent, files.active().orElseThrow()));
            return "Updated " + path;
        });
    }

    @Tool(name = HAS_PLAN, value = "Report the active plan and parked plan paths, oldest parked plan first. Does not return content.")
    public String hasPlan() { return answer(this::planPaths); }

    @Tool(name = PLAN_IMPLEMENTED, value = "Archive the completed active plan. Call only after implementation has been accepted.")
    public String planImplemented() { return answer(() -> archive(PlanFiles.Kind.DONE)); }

    @Tool(name = PLAN_PARK, value = "Archive the active plan as parked for later resumption.")
    public String planPark() { return answer(() -> archive(PlanFiles.Kind.PARKED)); }

    private String planPaths() {
        var paths = new ArrayList<String>();
        if (files.active().isPresent()) paths.add(PlanFiles.ACTIVE_PLAN);
        paths.addAll(files.parked());
        return paths.isEmpty() ? "No plan exists." : String.join(System.lineSeparator(), paths);
    }

    /**
     * R-PLN-8 (org.sterl.llmpeon.core/docs/plan-tool.md): the port may throw, the tool answers. The
     * reason reaches the agent and the user as the <b>same</b> string — one formatter
     * ({@link StringUtil#exceptionChain}), so neither channel can drift and no stack trace reaches
     * the model.
     */
    private String answer(Supplier<String> body) {
        try {
            return body.get();
        } catch (RuntimeException e) {
            if (ExceptionUtil.isCanceled(e)) throw e;                 // a cancellation stays a cancellation
            var reason = StringUtil.exceptionChain(e);
            onProblem(reason);
            return reason;
        }
    }

    /** Without an active plan there is nothing to archive — normal answer, but Jon asked to act, so he hears it. */
    private String archive(PlanFiles.Kind kind) {
        return files.archive(kind).map(path -> "Archived to " + path)
                .orElseGet(() -> { onProblem(NO_ACTIVE_PLAN); return NO_ACTIVE_PLAN; });
    }
}
