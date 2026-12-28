package org.sterl.llmpeon.compact;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.sterl.llmpeon.agent.AiAgent;
import org.sterl.llmpeon.shared.StringUtil;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.sterl.llmpeon.model.CompactResult;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.tool.ToolLoopRequest;
import org.sterl.llmpeon.tool.ToolService;

import dev.langchain4j.data.message.UserMessage;

/**
 * State-based compact decision at the end of a tool round, before the next model call (R-CC-18,
 * ADR-0070): one component, one decision — the hint-only event gate
 * ({@code ranTool(compactSession)} + {@code isCompactedThisTurn}) is gone.
 *
 * <p>Over the raw config budget ({@code used > autoCompactAfter}) the conversation is
 * compacted DIRECTLY — no ask to the model, so a budget-exceeding context can no longer die at the
 * model limit. Inside the top 8 % band only the hint fires (R-CC-4 dedup, R-CC-15 fallback).
 * The consequence of a compact hangs on this component (ADR-0070), for the direct path
 * and for the handover round ({@code handleCompactRound}).</p>
 *
 * <p><b>Stateless</b> (R-CC-18.5): every round decides on its own — a direct compact that does not
 * help ends the turn with an {@link IllegalStateException} (UC-CC-2), so nothing can leak into a
 * later round, a sub-loop or the next turn. The API error of the compressor call rides the turn's
 * {@code ApiRetry}, exactly like any model call of that turn.</p>
 *
 * <p><b>Two rules, two time points</b>: the in-loop direct compact applies
 * {@link #overRawBudget(int, int, int)} (over the raw config budget, R-CC-18.1), the pre-turn check
 * at the start of {@code AbstractAgent.doCall} applies {@link #overHintBand(int, int, int)} (over the
 * 95 % band, R-CC-20.2) — each caller uses its own rule, they never share a threshold.</p>
 */
public class HandleToolLoopCompactComponent {

    private static String riderSuffix(ToolExecutionResultMessage result) {
        var text = result.text();
        for (var placeholder : List.of(CompactConstants.COMPACT_SCHEDULED, CompactConstants.COMPACT_ALREADY_SCHEDULED)) {
            if (text.startsWith(placeholder)) return text.substring(placeholder.length());
        }
        return text;
    }

    public void handleCompactRound(ToolLoopRequest req, ChatResponse response,
            List<ToolExecutionResultMessage> results, Runnable ramAdded) {
        var agent = req.getAgent();
        var memory = req.getMemory();
        var mon = AiMonitor.nullSafety(req.getMonitor());
        var handover = req.compactHandover();
        req.clearPendingCompact();
        // R-CC-18.5: the handover compressor call rides the TURN's ApiRetry, like the direct path.
        var result = req.getRetry().call(mon, () -> agent.compact(mon, handover));
        if (result.status() != CompactResult.Status.COMPACTED) {
            var text = result.status() == CompactResult.Status.SKIPPED_SMALL
                    ? "🗜 Not needed only " + memory.size() + " message in context"
                    : "🗜 Compact failed: compressor returned no summary for " + agent.getName();
            var logText = result.status() == CompactResult.Status.SKIPPED_SMALL
                    ? "🗜 Compact called but skipped because of small context for " + agent.getName()
                            + memory.tokenDiagnosis() : text;
            mon.onTool(logText + " " + StringUtil.charsSuffix(text));
            var replaced = results.stream().map(r -> CompactConstants.TOOL_NAME.equals(r.toolName())
                    ? ToolExecutionResultMessage.from(r.id(), r.toolName(), text + riderSuffix(r)) : r).toList();
            memory.addResult(response, replaced, req.drainAfterResults(), ramAdded);
            return;
        }
        var otherCalls = response.aiMessage().toolExecutionRequests().stream()
                .filter(t -> !CompactConstants.TOOL_NAME.equals(t.name())).toList();
        var followUps = new ArrayList<UserMessage>(req.drainAfterResults());
        var riders = results.stream().filter(r -> CompactConstants.TOOL_NAME.equals(r.toolName()))
                .map(HandleToolLoopCompactComponent::riderSuffix).filter(s -> !s.isBlank())
                .collect(Collectors.joining("\n\n"));
        if (!riders.isBlank()) followUps.add(UserMessage.from(riders.strip()));
        if (otherCalls.isEmpty()) {
            for (var followUp : followUps) memory.add(followUp, ramAdded);
        } else {
            var otherResults = results.stream().filter(r -> !CompactConstants.TOOL_NAME.equals(r.toolName())).toList();
            var remaining = ChatResponse.builder().aiMessage(AiMessage.from(otherCalls))
                    .tokenUsage(response.tokenUsage()).build();
            // R-CC-22: only this round's usage is stale; without other calls the next response is fresh.
            memory.markProviderUsageStale();
            memory.addResult(remaining, otherResults, followUps, ramAdded);
        }
        memory.reevaluateTokens();
        req.staticMessages(agent.buildStaticMessages(mon));
    }

    /**
     * The in-loop over-budget rule (R-CC-18.1): over the RAW config budget with a compactable
     * history (R-CC-8) and the switch on (R-CIB-1: 0 = off). The caller runs the consequences
     * (ADR-0070). The pre-turn check uses {@link #overHintBand(int, int, int)} (R-CC-20.2).
     */
    public static boolean overRawBudget(int used, int budget, int messageCount) {
        return budget > 0 // R-CIB-1: 0 = off
                && used > budget // raw config — the PO slave factor applies only before a new task
                && messageCount > CompactConstants.MIN_COMPACT_MESSAGES; // R-CC-8
    }

    /**
     * R-CC-20.2: the pre-turn 95 % band of the raw budget, strict: exactly 95 % does not fire. Integer math on purpose:
     * {@code budget * 95L / 100} is the exact floor of 95 % with no floating-point rounding,
     * so the threshold is deterministic for every budget.
     */
    public static boolean overHintBand(int used, int budget, int messageCount) {
        return budget > 0 // R-CIB-1: 0 = off
                && used > budget * 95L / 100 // strict >, exact — not the double band below
                && messageCount > CompactConstants.MIN_COMPACT_MESSAGES; // R-CC-8
    }

    /**
     * The state-based decision, run after every tool round's {@code addResult}, before the next
     * model call.
     *
     * @param hasCompactTool true when THIS loop's tool set offers compactSession (R-CC-15) —
     *                       false takes the honest fallback even when a budget applies
     */
    public void handle(ToolLoopRequest req, boolean hasCompactTool) {
        var memory = req.getMemory();
        var agent = req.getAgent();
        var budget = req.getConfig().getAutoCompactAfter(); // raw config — the PO slave factor applies only before a new task
        if (budget <= 0) return; // R-CIB-1: 0 = off

        var used = memory.getTotalTokenUsed();
        if (overRawBudget(used, budget, memory.size())) { // R-CC-18.1 — over budget: compact directly, no hint
            if (agent == null) { // R-CC-8 already checked in overRawBudget
                fallbackHint(req); // R-CC-15: no owning agent to compact — honest out
                return;
            }
            var mon = AiMonitor.nullSafety(req.getMonitor());
            // R-CC-18.5: the compressor call rides the TURN's ApiRetry — same earned patience as any
            // model call of this turn. No catch: a cancel stays a cancel, an exhausted API error ends the turn.
            var result = req.getRetry().call(mon, () -> agent.compact(mon, null));
            if (result.status() == CompactResult.Status.COMPACTED) {
                memory.reevaluateTokens(); // R-CC-2: the counter holds the small post-compact estimate
                req.staticMessages(agent.buildStaticMessages(mon));
                // R-CT-8: no own line — `AbstractAgent.compact` sent the one end line for it
                return;
            }
            if (mon.isCanceled()) return; // the user stopped during the call — the loop's own cancel gate ends it
            throw new IllegalStateException("Context over budget (" + used + " of " + budget
                    + " tokens) and the direct compact of '" + agent.getName()
                    + "' did not help — turn stopped: " + result.resultLine()); // R-CC-18.5 / UC-CC-2
        }
        if (used <= budget * 92L / 100) return; // R-CC-18.3: nothing below the band
        if (memory.size() <= CompactConstants.MIN_COMPACT_MESSAGES) return; // R-CC-8
        if (agent == null || !hasCompactTool) fallbackHint(req); // R-CC-15
        else compactHint(req, agent, budget); // R-CC-4 dedup; text shows the gate budget (D5)
    }

    /**
     * Stuck path (think-only rounds): force bypasses the off-switch and the 92 % band — the
     * context is stuck, the hint is the only escape. R-CC-8 and the R-CC-4 dedup stay.
     */
    public void forceHint(ToolLoopRequest req, boolean hasCompactTool) {
        var memory = req.getMemory();
        if (memory.size() <= CompactConstants.MIN_COMPACT_MESSAGES) return; // R-CC-8
        var agent = req.getAgent();
        if (agent == null || !hasCompactTool) {
            fallbackHint(req); // R-CC-15
        } else {
            compactHint(req, agent, req.getConfig().getAutoCompactAfter()); // the gate budget, same source as handle
        }
    }

    /**
     * The compact hint (R-CC-4): one per memory — a cleared memory (successful compact) re-arms
     * it. The text shows the BUDGET the gate compared against ({@code budget} — the raw config
     * value): the hint must never lie about the limit.
     */
    private void compactHint(ToolLoopRequest req, AiAgent agent, int budget) {
        var memory = req.getMemory();
        if (memory.containsMessage(ToolService.COMPACT_HINT)) return;
        var used = memory.getTotalTokenUsed() + " of " + budget + " tokens used.";
        // R-CC-10: the diagnosis rides on the onTool LOG line only — the UserMessage below must
        // stay clean (it becomes LLM context; the diagnosis is not for the model).
        AiMonitor.nullSafety(req.getMonitor()).onTool("🗜 Compact hint for " + agent.getName() + " added! " + used + memory.tokenDiagnosis());
        // changes to this prompt only together with the compact tool description!
        req.addMessage(new UserMessage(ToolService.COMPACT_HINT + used + """
                Save durable facts to docs, memory or skills first, then call 'compactSession'.
                Write a terse 'handover' (no preamble, max 5 one-line bullets per section, skip empty sections) in this order:
                STANDING-RULES (no limit): still-valid user rules, verbatim, newest first
                WHAT: goal, decisions with rationale, plan/spec/task paths
                HOW: only design and changes not yet in files/git
                NEXT: next concrete step, open questions, blockers
                LESSONS-LEARNED: what worked and why, hard-won facts, solutions that took long to find, SKILL proposals
                Mark facts [verified] or [assumed].
                """));
    }

    /**
     * R-CC-15: the honest fallback — the context is (almost) full but cannot be compacted
     * (no owning agent / the tool set does not offer compactSession). Once per memory.
     */
    private void fallbackHint(ToolLoopRequest req) {
        var memory = req.getMemory();
        // avoid that a search agent or any other agent without a compact tools get stuck
        final var msg = "Your context window is almost full and cannot be compacted. " +
                "Stop calling tools now and give your best final answer with what you have so far.";
        if (!memory.containsMessage(msg)) {
            req.addMessage(new UserMessage(msg));
            AiMonitor.nullSafety(req.getMonitor()).onTool("Info for search agent added to return now a result, context full: " + memory.getTotalTokenUsed());
        }
    }
}
