package org.sterl.llmpeon.poagent.tools;

import java.io.UncheckedIOException;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Function;
import java.util.function.IntSupplier;

import org.sterl.llmpeon.agent.AiAgent;
import org.sterl.llmpeon.context.ContextItem;
import org.sterl.llmpeon.context.SimpleContextItem;
import org.sterl.llmpeon.model.CompactResult;
import org.sterl.llmpeon.plan.PlanFiles;
import org.sterl.llmpeon.prompt.PeonPaths;
import org.sterl.llmpeon.prompt.PromptLoader;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.shared.ArgsUtil;
import org.sterl.llmpeon.shared.AssignmentMonitor;
import org.sterl.llmpeon.shared.CallStats;
import org.sterl.llmpeon.shared.StatsLine;
import org.sterl.llmpeon.shared.StringUtil;
import org.sterl.llmpeon.tool.tools.AbstractTool;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import lombok.Setter;

/**
 * Jon's delegate tools. Older version -- should be replaced by a 
 * generic Agent Delegation Tool - which hold a {@link Map} of agents.
 */
public class PoDelegateTool extends AbstractTool {

    public static final String TALK_PLAN = "talkPlan";
    public static final String REVIEW_PLAN_AGENT = "reviewPlanAgent";
    public static final String PLAN_WITH_PLAN_AGENT = "planWithPlanAgent";
    public static final String ASK_DEV = "askDev";
    public static final String BUILD_WITH_DEV = "buildWithDev";

    @FunctionalInterface
    public interface DelegationListener {
        void call(CallStats stats, AiAgent agent);
    }
    @Setter
    private volatile CallStats.CallStatsListener<AiAgent> startListener;
    @Setter
    private volatile CallStats.CallStatsListener<AiAgent> endListener;

    /**
     * Build discipline injected into the Dev slave only when it builds from a
     * released plan.
     */
    private static final String DEV_BUILD_LOOP = PromptLoader
            .load("dev-build-loop.md");
    /**
     * Plan-writing discipline injected into the Plan slave when Jon asks it to
     * write the plan.
     */
    private static final String PLAN_WRITE_LOOP = PeonPaths
            .resolve(PromptLoader.load("plan-write-loop.md"));

    /**
     * R-PLN-6 (org.sterl.llmpeon.core/docs/plan-tool.md): the plan's place is a standing order of
     * every delegation while an active plan exists. The content travels only with a build or review
     * order; the location is checked per delegation so a newly saved plan is named in the next order.
     * The location is information, not a tool parameter (R-PLN-1).
     */
    private static final ContextItem PLAN_LOCATION = new SimpleContextItem("Active plan",
            "The active plan lives at " + PlanFiles.ACTIVE_PLAN + " — read it with planRead.");

    /**
     * Paul: the slaves compact at 70 % of the shared budget — before a new task lands, so the
     * throw-away context never chokes the delegation (A-0021 factor, now owned by this tool).
     */
    private static final double SLAVE_COMPACT_FACTOR = 0.7;

    /** Base turn orders, resolved per slave (e.g. the agent-specific AGENTS-<agent>.md). */
    private final Function<AiAgent, List<ContextItem>> ordersFor;

    /**
     * Live supplier for the shared staging budget ({@code autoCompactAfter}) — read per
     * delegation so a config reload changes the threshold without a rebuild (0 = off, R-CIB-1).
     */
    private final IntSupplier autoCompactAfter;

    private final AiAgent plan; // the Plan slave
    private final AiAgent review; // the Review slave
    private final AiAgent dev; // the Dev slave

    private final PlanFiles planFiles;

    public PoDelegateTool(AiAgent plan, AiAgent review, AiAgent dev, PlanFiles planFiles,
            Function<AiAgent, List<ContextItem>> ordersFor, IntSupplier autoCompactAfter) {
        this.plan = plan;
        this.dev = dev;
        this.review = review;
        this.planFiles = planFiles;
        this.ordersFor = ordersFor;
        this.autoCompactAfter = autoCompactAfter;
    }

    @Tool(name = PoDelegateTool.TALK_PLAN, value = "Ask your Plan team member a direct question or discuss an approach — no plan is written. Use planWithPlanAgent when you want the plan itself. Returns the team member's reply.")
    public String talkPlan(@P(name = "prompt") String prompt) {
        return dispatch(plan, prompt, ordersFor.apply(plan));
    }
    
    @Tool("Wipe Plan back to blank — the next task is UNRELATED and the old state would only create drift. Use compactPlan instead when the same task continues.")
    public void clearPlan() {
        plan.getMemory().clear();
        reportAction(plan, "reset");
    }
    
    @Tool("Compact Plan — the SAME task continues but the history got long. Keeps the gist, frees context. Use clearPlan instead when the next task is unrelated.")
    public String compactPlan() {
        return compact(plan);
    }

    @Tool(name = PoDelegateTool.PLAN_WITH_PLAN_AGENT, 
            value = "Have your Plan team member write/refine the plan into "
            + PeonPaths.PLAN_FILE
            + " with the plan tools — he writes only that plan file, never code or docs, plans continuously and asks you if something is unclear. Returns the team member's reply.")
    public String planWithPlanAgent(@P(name = "prompt") String prompt) {
        var orders = new LinkedList<>(ordersFor.apply(plan));
        orders.add(new SimpleContextItem("Plan instructions", PLAN_WRITE_LOOP));
        return dispatch(plan, prompt, orders);
    }
    
    @Tool(name = PoDelegateTool.REVIEW_PLAN_AGENT,
            value = "Review team member reviews a plan's implementation. The current active plan's content travels with the order. "
                  + "Name the feature-doc paths too: he compares plan, code and docs and reports deviations with a verdict (ACCEPTED/CONCERNS/REJECTED) without fixing anything.")
    public String reviewPlanAgent(@P(name = "prompt") String prompt) {
        return dispatch(review, prompt, ordersFor.apply(review), "Plan to review");
    }

    @Tool("Wipe Review back to blank — the next task is UNRELATED and the old state would only create drift. Use compactReview instead when the same task continues.")
    public void clearReview() {
        review.getMemory().clear();
        reportAction(review, "reset");
    }

    @Tool("Compact Review — the SAME task continues but the history got long. Keeps the gist, frees context. Use clearReview instead when the next task is unrelated.")
    public String compactReview() {
        return compact(review);
    }

    @Tool(name = PoDelegateTool.ASK_DEV, value = "Ask your Dev team member a direct question about the code or its progress — no build is triggered. For a small, self-contained change he may write directly; once several files or new behaviour are involved, plan it first with planWithPlanAgent. Returns the team member's reply.")
    public String askDev(@P(name = "prompt") String prompt) {
        return dispatch(dev, prompt, ordersFor.apply(dev));
    }

    @Tool(name = PoDelegateTool.BUILD_WITH_DEV,
            value = "Have your Dev team member implement the released plan, increment by increment — only what you released, never more or less. The current active plan's content travels with the order. Returns the team member's reply.")
    public String buildWithDev(@P(name = "prompt") String prompt) {
        return dispatch(dev, prompt, ordersFor.apply(dev), "Released plan");
    }
    
    @Tool("Wipe Dev back to blank — the next task is UNRELATED and the old state would only create drift. Use compactDev instead when the same task continues.")
    public void clearDev() {
        dev.getMemory().clear();
        reportAction(dev, "reset");
    }
    
    @Tool("Compact Dev — the SAME task continues but the history got long. Keeps the gist, frees context. Use clearDev instead when the next task is unrelated.")
    public String compactDev() {
        return compact(dev);
    }
    
    private String compact(AiAgent slave) {
        return switch (slave.compact(monitor, null).status()) {
            case COMPACTED -> {
                // R-CT-8: no own line — the slave's compact already sent the one end line via onTool
                var toolResult = slave.getName() + " compacted. " + contextUsed(slave);
                yield toolResult;
            }
            // honest skip (R16 guard) — memory untouched, so N is exact
            case SKIPPED_SMALL -> "Nothing to compact (" + slave.getMemory().size() + " messages)";
            case FAILED_EMPTY -> "Compact failed: compressor returned no summary for " + slave.getName();
        };
    }

    /**
     * The Plan slave, an eager shared instance also exposed via the
     * PO team.
     */
    public AiAgent getPlanSlave() {
        return plan;
    }

    /**
     * The Review slave, an eager shared instance also exposed via the
     * PO team.
     */
    public AiAgent getReviewSlave() {
        return review;
    }

    /**
     * The Dev slave, an eager shared instance also exposed via the PO
     * team.
     */
    public AiAgent getDevSlave() {
        return dev;
    }

    /**
     * R-PLN-8: an unreadable plan must not stop the delegation; it travels without a plan and
     * reports the read failure once. Without a selected project build/review do not start;
     * plan-free delegations continue without a plan.
     */
    private Optional<String> activePlanContent(boolean requiresProject) {
        try {
            return planFiles.active().filter(StringUtil::hasValue);
        } catch (IllegalArgumentException e) {
            if (requiresProject) throw e;
            return Optional.empty();
        } catch (UncheckedIOException e) {
            onProblem(StringUtil.exceptionChain(e));
            return Optional.empty();
        }
    }

    private String dispatch(AiAgent target, String prompt,
            List<ContextItem> orders) {
        return dispatch(target, prompt, orders, null);
    }

    private String dispatch(AiAgent target, String prompt,
            List<ContextItem> orders, String planContentLabel) {
        ArgsUtil.requireNonBlank(prompt, "prompt");
        var activePlan = activePlanContent(planContentLabel != null);
        var standingOrders = new LinkedList<>(orders);
        activePlan.ifPresent(content -> {
            if (planContentLabel != null) {
                standingOrders.add(new SimpleContextItem(planContentLabel, content));
                if (target == dev) {
                    standingOrders.add(new SimpleContextItem("Reading dev loop instructions", DEV_BUILD_LOOP));
                }
            }
            standingOrders.add(PLAN_LOCATION);
        });
        target.setTurnContextSupplier(() -> standingOrders);
        var assignment = new AssignmentMonitor(monitor);
        compactSlaveBeforeDelegation(target, assignment);

        // TODO custom style for the UI as agent message ...
        onTool(target.getName() + " start: " + System.lineSeparator() + prompt);
        
        return CallStats.run((a, t) -> {
            try {
                final var response = target.call(prompt, assignment);
                t.stop();
                final var statsLine = assignmentLine(target, false, t, assignment);
                final var answer = response != null
                        ? response.aiMessage().text()
                        : null;

                final var result = StringUtil.hasValue(answer)
                        ? statsLine + System.lineSeparator() + answer
                        : statsLine + System.lineSeparator() + target.getName() + " returned no result";
                onTool(statsLine + " " + StringUtil.charsSuffix(result));
                return result;
            } catch (IllegalStateException e) {
                t.stop();
                var line = assignmentLine(target, true, t, assignment);
                onProblem(line + " " + e.getMessage());
                return line + System.lineSeparator() + "Failed: " + target.getName() + " " + e.getMessage();
            }
        }, target, startListener, endListener);
    }

    private String assignmentLine(AiAgent target, boolean failed, CallStats stats, AssignmentMonitor assignment) {
        var memory = target.getMemory();
        var percent = autoCompactAfter.getAsInt() > 0
                ? OptionalInt.of(target.tokenContextUsedInPercent()) : OptionalInt.empty();
        return StatsLine.of(target.getName(), failed, stats, memory.getTotalTokenUsed(),
                memory.isTokenEstimate(), percent, assignment.tokens(), assignment.compacts(), locale());
    }

    private Locale locale() {
        return request == null ? Locale.getDefault() : request.getConfig().effectiveLocale();
    }

    /** Paul: 0.7 des geteilten Budgets — vor der Delegation compacten, sonst stirbt der Task. */
    private void compactSlaveBeforeDelegation(AiAgent slave, AiMonitor assignment) {
        var budget = autoCompactAfter.getAsInt();
        if (budget <= 0) return;                                   // R-CIB-1: 0 = off
        if (slave.getMemory().getTotalTokenUsed() <= (int) (budget * SLAVE_COMPACT_FACTOR)) return;
        var result = slave.compact(assignment, null);                    // R-CT-8: its compact sends the one end line
        if (result.status() != CompactResult.Status.COMPACTED) return;
    }

    private void reportAction(AiAgent target, String action) {
        onTool(target.getName() + " " + action + ".");
    }

    private String contextUsed(AiAgent agent) {
        var memory = agent.getMemory();
        return "Context: " + StringUtil.estimateAware(memory.isTokenEstimate(), String.valueOf(memory.getTotalTokenUsed()))
                + " token - " + agent.tokenContextUsedInPercent() + "% used.";
    }
}
