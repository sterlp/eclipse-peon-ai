package org.sterl.llmpeon.agent;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.sterl.llmpeon.agent.model.UserInput;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.compact.CompactConstants;
import org.sterl.llmpeon.compact.CompactFeedback;
import org.sterl.llmpeon.compact.CompactService;
import org.sterl.llmpeon.compact.HandleToolLoopCompactComponent;
import org.sterl.llmpeon.context.ContextItem;
import org.sterl.llmpeon.exception.ExceptionUtil;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.model.CompactResult;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.shared.CallStats;
import org.sterl.llmpeon.shared.ChatMessageUtil;
import org.sterl.llmpeon.shared.StringUtil;

final class AgentCompaction {
    private final ThreadSafeMemory memory;
    private final ConfiguredChatModel configuredModel;
    private final UserMessageBuilder messageBuilder;
    private final TurnOrders turnOrders;
    private final Supplier<List<ContextItem>> context;
    private final AtomicBoolean working;
    private final Runnable startTurn;
    private final Supplier<Instant> turnStart;
    private final Supplier<String> name;
    private final Runnable resetSystemMessage;
    private final Consumer<Boolean> compacting;

    AgentCompaction(ThreadSafeMemory memory, ConfiguredChatModel configuredModel,
            UserMessageBuilder messageBuilder, TurnOrders turnOrders, Supplier<List<ContextItem>> context,
            AtomicBoolean working, Runnable startTurn, Supplier<Instant> turnStart,
            Supplier<String> name, Runnable resetSystemMessage, Consumer<Boolean> compacting) {
        this.memory = memory;
        this.configuredModel = configuredModel;
        this.messageBuilder = messageBuilder;
        this.turnOrders = turnOrders;
        this.context = context;
        this.working = working;
        this.startTurn = startTurn;
        this.turnStart = turnStart;
        this.name = name;
        this.resetSystemMessage = resetSystemMessage;
        this.compacting = compacting;
    }

    /** Pre-turn compact runs before the fresh message enters memory (R-CC-20.2). */
    @Nullable CompactRun preTurnCompact(AiMonitor monitor) {
        if (!HandleToolLoopCompactComponent.overHintBand(memory.getTotalTokenUsed(),
                configuredModel.getConfig().getAutoCompactAfter(), memory.size())) return null;
        CompactRun run;
        try {
            run = runCompact(monitor, null);
        } catch (RuntimeException e) {
            if (ExceptionUtil.isCanceled(e)) throw e;
            AiMonitor.nullSafety(monitor).onProblem("Pre-turn compact failed: " + e.getMessage());
            return null;
        }
        if (run.result().status() == CompactResult.Status.SKIPPED_SMALL) return null;
        if (run.result().status() == CompactResult.Status.COMPACTED) {
            memory.reevaluateTokens();
        }
        return run;
    }

    CompactResult compact(AiMonitor monitor, @Nullable String handover) {
        var run = runCompact(monitor, handover);
        announce(monitor, run);
        return run.result();
    }

    record CompactRun(CompactResult result, CallStats stats, int messageCountAfter,
                      int tokensAfter) {}

    private CompactRun runCompact(AiMonitor monitor, @Nullable String handover) {
        var callStats = CallStats.start();
        var mon = AiMonitor.nullSafety(monitor);
        boolean acquired = working.compareAndSet(false, true);
        if (acquired) startTurn.run();
        CompactResult result;
        try {
            result = doCompact(mon, handover);
        } finally {
            if (acquired) working.set(false);
        }
        return new CompactRun(result, callStats, memory.size(), memory.getTotalTokenUsed());
    }

    /** R-CT-7/8: publish the reset before the end line so the line survives the rebuild. */
    void announce(AiMonitor monitor, CompactRun run) {
        var mon = AiMonitor.nullSafety(monitor);
        var result = run.result();
        if (result.status() != CompactResult.Status.SKIPPED_SMALL) {
            mon.onCompactCompleted(name.get(), result);
        }
        if (result.status() == CompactResult.Status.COMPACTED) {
            mon.onTool(CompactFeedback.endLine(name.get(), result, run.messageCountAfter(),
                    run.tokensAfter(), run.stats()));
        }
    }

    private CompactResult doCompact(AiMonitor monitor, @Nullable String handover) {
        var text = StringUtil.trimToEmpty(handover);
        boolean useHandover = text.length() >= CompactConstants.HANDOVER_MIN_CHARS;
        if (!useHandover && memory.size() < CompactConstants.MIN_COMPACT_MESSAGES) return CompactResult.skippedSmall();
        compacting.accept(true);
        try {
            var messages = memory.getCopy();
            CompactResult result = null;
            if (!useHandover) {
                var requestTokens = memory.getLastProviderInputTokens();
                var compactCfg = configuredModel.getConfig().compactAgentConfig();
                monitor.onTool(CompactFeedback.startLine(name.get(), messages.size(),
                        ChatMessageUtil.estimateTokens(messages), compactCfg.getModel()));
                result = new CompactService(configuredModel).compact(
                        name.get(), messages, memory.tokenDiagnosis(), requestTokens, monitor, turnStart.get());
            }
            if (result != null && result.status() == CompactResult.Status.FAILED_EMPTY) {
                monitor.onProblem("Compact failed: " + result.cause());
                return result;
            }
            memory.clear();
            resetSystemMessage.run();
            // Only reseed the summary, not the compressor's token usage or thinking (R-CC-9).
            messageBuilder.build(turnOrders.snapshot(), messageBuilder.contextInputs(memory, context, monitor),
                    UserInput.of(CompactConstants.REINSERT_MARKER
                            + System.lineSeparator() + System.lineSeparator() + (useHandover ? text : result.summary())
                            + (!useHandover && !text.isBlank() ? System.lineSeparator() + System.lineSeparator() + text : "")))
                    .ifPresent(memory::add);
            if (useHandover) {
                result = CompactResult.compacted(new CompactResult.Stats(messages.size(),
                        ChatMessageUtil.estimateTokens(messages), ChatMessageUtil.estimateTokens(memory.getCopy()),
                        CompactResult.Stage.NONE, 0, text.length(), null, 0, null, true), text);
            }
            return result;
        } finally {
            compacting.accept(false);
        }
    }
}
