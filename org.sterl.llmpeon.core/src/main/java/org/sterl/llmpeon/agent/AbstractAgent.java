package org.sterl.llmpeon.agent;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.sterl.llmpeon.agent.model.ContextInput;
import org.sterl.llmpeon.agent.model.QueuedInput;
import org.sterl.llmpeon.agent.model.TaggedInput;
import org.sterl.llmpeon.agent.model.UserInput;
import org.sterl.llmpeon.ai.AgentConfig;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.model.CompactResult;
import org.sterl.llmpeon.context.ContextItem;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.plan.ProjectPlanTool;
import org.sterl.llmpeon.queuedmessages.QueuedUserMessages;
import org.sterl.llmpeon.queuedmessages.UserMessageQueue;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.shared.OwnerMonitor;
import org.sterl.llmpeon.shared.StringUtil;
import org.sterl.llmpeon.tool.LoopOwner;
import org.sterl.llmpeon.tool.ToolLoopRequest;
import org.sterl.llmpeon.tool.ToolPolicy;
import org.sterl.llmpeon.tool.ToolService;
import org.sterl.llmpeon.tool.component.SmartToolExecutor;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public abstract class AbstractAgent implements AiAgent {

    @Getter
    protected final ThreadSafeMemory memory;
    protected final ConfiguredChatModel configuredModel;

    protected final ToolService toolService;

    private UserMessageQueue messageQueue = new UserMessageQueue();
    private final AtomicBoolean working = new AtomicBoolean(false);
    /** R-CT-4: own compact indicator for the roster 🟡 — display only, the lock stays {@code working}.
     *  Volatile: the header reads it from the UI thread while a compact job sets it. */
    private volatile boolean compacting = false;

    /** R20: start of the current turn. Owned by the agent; set only when the working flag is acquired. */
    private volatile Instant turnStart;

    private Clock clock = Clock.systemUTC();

    private volatile String systemMessage = null;
    /**
     * Build only once
     */
    private List<ContextItem> staticContext;
    private Supplier<List<ContextItem>> turnContextSupplier;
    private final UserMessageBuilder messageBuilder = new UserMessageBuilder();
    private final QueuedMessageDelivery delivery = new QueuedMessageDelivery();
    private final AgentCompaction compaction;
    private final TurnOrders turnOrders = new TurnOrders();

    protected AbstractAgent(ConfiguredChatModel configuredModel, ToolService toolService) {
        this(configuredModel, toolService, new ThreadSafeMemory());
    }

    protected AbstractAgent(ConfiguredChatModel configuredModel, ToolService toolService, ThreadSafeMemory memory) {
        this.toolService = toolService;
        this.configuredModel = configuredModel;
        this.memory = Objects.requireNonNull(memory, "ThreadSafeMemory cannot be null");
        this.compaction = new AgentCompaction(memory, configuredModel, messageBuilder, turnOrders,
                () -> turnContextSupplier == null ? List.of() : turnContextSupplier.get(),
                working, () -> turnStart = Instant.now(clock), () -> turnStart,
                this::getName, () -> systemMessage = null, value -> compacting = value);

        Objects.requireNonNull(this.configuredModel, "ConfiguredChatModel cannot be null");
        Objects.requireNonNull(this.toolService, "ToolService cannot be null");
    }

    /**
     * Derives the per-agent history file from the injected <b>state directory</b> — the directory
     * that contains the {@code <agent>-history.jsonl} files directly (no {@code state} segment).
     * Callers decide where the state lives (ADR-0041 R2: workspace metadata for the plugin,
     * {@link org.sterl.llmpeon.ai.LlmConfig#stateDirectory()} for headless).
     */
    protected static Path historyFile(Path stateDir, String agentName) {
        return stateDir.resolve(safeAgentName(agentName) + "-history.jsonl");
    }

    private static String safeAgentName(String agentName) {
        if (agentName == null || agentName.isBlank()) return "_agent";
        var safe = agentName.replaceAll("[^A-Za-z0-9._-]", "_");
        return safe.isBlank() ? "_agent" : safe;
    }

    /**
     * Per-agent {@link AgentConfig} used for every request of this agent (provider, model, think,
     * temperature). Default is the dev/base config; agents override to pick their model+think.
     */
    public AgentConfig getConfig() {
        return configuredModel.getConfig().devAgentConfig();
    }

    /** Dev/default model thinking support. Plan/Custom override. */
    @Override
    public boolean isThinkSupported() {
        return configuredModel.getConfig().isThinkSupported();
    }

    /**
     * The agent slot whose stored tool allowlist ({@code llm.agent.<id>.tools}) applies to this
     * agent; {@code null} = no allowlist (all tools). Same slot as the model ({@link #modelSlot()},
     * overridden by Dev/Plan/PO/Review) — one slot per agent.
     */
    protected String toolAllowlistSlot() {
        return modelSlot();
    }

    /**
     * Class-based tool restriction (e.g. no edit tools for Plan). The stored allowlist can only
     * NARROW this set, never widen it: the effective filter is {@code classFilter ∧ allowlist}.
     */
    protected Predicate<SmartToolExecutor> classFilter() {
        return ProjectPlanTool.forTeam();
    }

    /**
     * The ONE composition (R-ATC-8): the runtime filter and the preview both build on it —
     * the class filter AND the allowlist parsed from the given raw CSV.
     */
    private Predicate<SmartToolExecutor> filterFor(String rawCsv) {
        var allow = ToolPolicy.nameFilter(rawCsv);
        var cls = classFilter();
        return exec -> cls.test(exec) && allow.test(exec.getSpec().name());
    }

    /**
     * Filters the built-in tools this agent may call. The allowlist is read <b>per call</b> from
     * the live config — persistent agents are NOT rebuilt on a config change (R-ATC-7), so a
     * per-call read is the only way a stored allowlist takes effect without a restart.
     *
     * <p>The set only changes on config changes (like any tool-set change) and stays stable
     * within a session — the KV-cache caveat still applies to config edits:
     * https://github.com/ggml-org/llama.cpp/issues/22746#issuecomment-4630455537
     */
    protected Predicate<SmartToolExecutor> getToolFilter() {
        return filterFor(storedAllowlist());
    }

    /**
     * Filters tool names — applied to MCP specs, which {@link #getToolFilter()} cannot see;
     * together both apply the allowlist to ALL tools (built-in + MCP, R-ATC-6). Read per call
     * like {@link #getToolFilter()}.
     */
    protected Predicate<String> getToolNameFilter() {
        return ToolPolicy.nameFilter(storedAllowlist());
    }

    /** The stored raw CSV for this agent's slot; {@code null} when the slot is unset or the key absent. */
    private String storedAllowlist() {
        var slot = toolAllowlistSlot();
        return slot == null ? null : configuredModel.getConfig().toolAllowlist(slot);
    }

    /**
     * Preview (R-ATC-8): the sorted names of ALL tools (built-in + MCP) that would be active for the
     * GIVEN raw CSV — via the shared {@link ToolService#activeNames(Predicate, Predicate)}, the exact
     * composition the runtime filter uses, so the preview can never drift from what the agent
     * actually sends. The CSV is the value the user typed, not necessarily the stored one.
     */
    public List<String> resolveActiveTools(String rawCsv) {
        return toolService.activeNames(classFilter(), ToolPolicy.nameFilter(rawCsv));
    }

    /** Reuses {@link #getToolFilter()} so it matches exactly what the agent sends at runtime. */
    @Override
    public boolean isToolActive(SmartToolExecutor exec) {
        return getToolFilter().test(exec);
    }

    /** Reuses {@link #getToolNameFilter()} (the MCP name allowlist). */
    @Override
    public boolean isMcpToolActive(String toolName) {
        return getToolNameFilter().test(toolName);
    }

    @Override
    public boolean isWorking() {
        return working.get();
    }

    /** R-CT-4: true only while a compact actually runs (never for the R16 skip) — the roster 🟡. */
    @Override
    public boolean isCompacting() {
        return compacting;
    }

    /**
     * Queue a message for follow-up while the agent is working.
     * @return true if a new queue entry was created, false if silently merged into existing batch
     */
    @Override
    public boolean queueMessage(String msg) {
        return queueMessage(UserInput.of(msg));
    }

    @Override
    public boolean queueMessage(UserInput input) {
        return messageQueue.add(input);
    }

    /**
     * Rule 8: the urgent lane of the agent's own queue — under the queue's monitor, which is the
     * monitor of the turn-slot hand-over (Rule 10), so a „!" sent while the turn releases is taken
     * by that turn instead of stranding. Never a memory write.
     */
    @Override
    public void queueUrgentMessage(String msg) {
        synchronized (messageQueue) {
            messageQueue.addUrgent(msg);
        }
    }

    /** Rule 11: the urgent lane for the round's tool result (urgent entries never carry attachments, Rule 13). */
    @Override
    public List<String> takeUrgentMessages(AiMonitor monitor) {
        return takeInputs(monitor, messageQueue::drainUrgent).stream().map(UserInput::text).toList();
    }

    /** Rule 12, legacy text form; refuses before draining when attachments wait — see {@link #takeAllInputs}. */
    @Override
    public List<String> takeAllMessages(AiMonitor monitor) {
        synchronized (messageQueue) {
            if (messageQueue.hasAttachments()) throw new IllegalStateException("queued attachments cannot be taken as plain text");
            return takeAllInputs(monitor).stream().map(UserInput::text).toList();
        }
    }

    /** Rule 12/13: BOTH lanes, ordered by insertion time, attachments intact, text disclosure-formatted. */
    @Override
    public List<UserInput> takeAllInputs(AiMonitor monitor) {
        return takeInputs(monitor, messageQueue::drainAllEntries);
    }

    /** Rule 13: the tool round's results are in the memory — what its tools took is delivered. */
    @Override
    public void queuedInputsCommitted() {
        delivery.commitRound(messageQueue);
    }

    private List<UserInput> takeInputs(AiMonitor monitor, Supplier<List<QueuedInput>> lane) {
        return delivery.takeInputs(messageQueue, monitor, lane);
    }

    /** Test seam: swap the queue (fixed {@code Clock} for Rule 9 Queued-At tests). Package-private.
     *  The instance is also the monitor of the turn-slot hand-over — swap it before a turn, never
     *  during one, or claim and release stop being ordered against the enqueues. */
    void setMessageQueue(UserMessageQueue queue) { this.messageQueue = queue; }

    /** Test seam: fixed clock for R20 turn-time tests. Package-private. */
    void setClock(Clock clock) { this.clock = clock; }

    public int tokenContextUsedInPercent() {
        float used = memory.getTotalTokenUsed();
        if (used < 100) return 0;
        return Math.round(100f * used / configuredModel.getConfig().getAutoCompactAfter());
    }

    public boolean hasUserText(String message) {
        if (StringUtil.hasNoValue(message)) return true;
        return this.memory.containsUserMessage(message);
    }

    /**
     * Stamps every line emitted below this entry with our id — the one place a turn's own lines get
     * their owner (ADR-0078). Nested producers wrap it again and win, see {@link OwnerMonitor}.
     */
    private AiMonitor stamped(AiMonitor monitor) {
        return new OwnerMonitor(getName(), monitor);
    }

    @Override
    public ChatResponse call(String initialMessage, AiMonitor monitor) {
        return call(UserInput.of(initialMessage), monitor);
    }

    @Override
    public ChatResponse call(UserInput initial, AiMonitor monitor) {
        monitor = stamped(monitor);
        // Self-enforcing slot claim, atomic with the enqueue under the queue's monitor — contract and
        // boundary (claim side): Rule 10, org.sterl.llmpeon.core/docs/queued-user-messages.md
        boolean acquired = claimTurnSlotOrQueue(initial);
        if (acquired) turnStart = Instant.now(clock);
        boolean slotReleased = false; // the loop's hand-over may already have released it
        try {
            if (!acquired) return null;

            ChatResponse lastResponse = null;
            try {
                // taken is not delivered (Rule 13): the delivery keeps every taken input until it is in the memory
                var next = delivery.startInput(messageQueue, initial);
                do {
                    lastResponse = doCall(next, monitor);
                    var polled = delivery.pollNext(messageQueue);
                    if (polled == null && lastResponse != null && !monitor.isCanceled()) {
                        // nothing polled and the turn is over: hand the slot over — under the queue's
                        // monitor, so an input that arrived since the poll stays ours to answer
                        polled = nextQueuedEntryOrReleaseSlot();
                        slotReleased = polled == null;
                    }
                    if (polled != null) {
                        monitor.onTool(QueuedUserMessages.readingLine(messageQueue, polled));
                        next = QueuedUserMessages.followUp(messageQueue, polled);
                    } else {
                        next = null;
                    }
                } while (next != null && lastResponse != null && !monitor.isCanceled());
            } catch (Exception e) {
                delivery.preserveOnAbort(messageQueue, memory, monitor);
                throw e;
            }

            // Cancellation exit from the loop: keep what no turn answered (Rule 4/13)
            if (!slotReleased && monitor.isCanceled()) {
                delivery.preserveOnAbort(messageQueue, memory, monitor);
            }

            return lastResponse;
        } finally {
            if (acquired && !slotReleased) working.set(false);
        }
    }

    /**
     * Takes the turn slot, or hands the input to whoever holds it — both under the queue's monitor,
     * which is the monitor every enqueue takes. That single critical section is what closes the
     * release window: a caller either finds the slot free and runs its own turn, or it joins a turn
     * that provably has not released yet and therefore still has a look at the queue coming. Claim in
     * one section and queue in the next, and an input could be rejected by a turn that released in
     * between and then queued behind that release — waiting for nobody.
     *
     * @return true if the caller owns the slot; false if the input is queued for the running turn
     */
    private boolean claimTurnSlotOrQueue(UserInput initial) {
        synchronized (messageQueue) {
            if (working.compareAndSet(false, true)) return true;
            messageQueue.add(initial); // already running: that turn answers it
            return false;
        }
    }

    /**
     * Ends a turn's claim on its queue atomically with the last look at it: under the queue's monitor
     * it returns the entry that arrived since the caller's poll, or releases {@code working} when the
     * queue really is empty (only the slot holder polls, so an empty poll means empty queue).
     * <p>
     * Releasing without that atomicity left an input that arrived between the last
     * {@code pollNext()} and {@code working.set(false)} waiting for a turn that had already ended: no
     * answer, and with one {@code done} per turn (aifactory {@code ProjectRuntime#submit}) no
     * end-of-turn event either — it waited until an unrelated send picked it up.
     *
     * @return the entry this turn still has to answer; {@code null} means the slot was released
     */
    private QueuedInput nextQueuedEntryOrReleaseSlot() {
        synchronized (messageQueue) {
            var entry = delivery.pollNext(messageQueue);
            if (entry == null) working.set(false);
            return entry;
        }
    }

    @Override
    public String drainQueue() {
        // Interface contract stays String; the queue now carries the queuedAt timestamp (Rule 9)
        var drained = messageQueue.drainAll();
        return drained == null ? null : drained.text();
    }

    /** @return the number of queued messages waiting to be processed. */
    @Override
    public int getQueuedMessageCount() {
        return messageQueue.size();
    }

    /** Turn-scoped context (idempotent via contains-check) plus the user's input as the turn's one message. */
    private void addTurnMessage(UserInput input, AiMonitor monitor, Runnable ramAdded) {
        messageBuilder.build(turnOrders.snapshot(), messageBuilder.contextInputs(memory, turnContextSupplier, monitor), input)
                .ifPresent(m -> memory.add(m, ramAdded));
    }

    /** Execute a single LLM+tool turn for the given message. */
    protected ChatResponse doCall(UserInput input, AiMonitor monitor) {
        var preTurn = compaction.preTurnCompact(monitor); // R-CC-20.2: over 95 % of the raw budget, before the fresh message enters
        turnOrders.beginTurn();
        try {
            // Inject turn-scoped context on every turn (idempotent via contains-check)
            delivery.commitTurn(messageQueue, ram -> addTurnMessage(input, monitor, ram));
            // R-CT-7: the pre-turn compact is announced only after the memory add — a listener rebuilding
            // the UI from the memory then sees summary + fresh message (UC-CT-16).
            if (preTurn != null) compaction.announce(monitor, preTurn);
            monitor.onCallStart(input.text());

            var start = Instant.now();
            var staticMessages = buildStaticMessages(monitor);
            var response = executeLoop(staticMessages, monitor);

            var duration = Duration.between(start, Instant.now());
            monitor.onCallCompleted(response, duration);
            return response;
        } finally {
            turnOrders.endTurn();
        }
    }
    
    private ChatResponse executeLoop(List<ChatMessage> staticMessages, AiMonitor monitor) {
        return toolService.executeLoop(
                ToolLoopRequest.builder()
                    .memory(memory)
                    .chatModel(configuredModel)
                    .staticMessages(staticMessages)
                    .monitor(monitor)
                    .toolFilter(getToolFilter())
                    .toolNameFilter(getToolNameFilter())
                    .writeValidator(getWriteValidator())
                    .owner(LoopOwner.of(this, base -> getConfig()))
                    .turnStart(turnStart)
                    .build()
                );
    }


    @Override
    public CompactResult compact(AiMonitor monitor, @org.jspecify.annotations.Nullable String handover) {
        return compaction.compact(stamped(monitor), handover);
    }

    /** Set static context items rendered into the system prompt on every rebuild. */
    public void setStaticContext(List<ContextItem> context) {
        this.staticContext = context;
        this.systemMessage = null;
    }

    @Override
    public List<ContextItem> getStaticContext() {
        return staticContext != null ? staticContext : List.of();
    }

    /** Set turn-scoped context supplier — items injected after compact or on first call. */
    public void setTurnContextSupplier(Supplier<List<ContextItem>> supplier) {
        this.turnContextSupplier = supplier;
    }

    @Override
    public void addOneTimeOrder(ContextInput order) {
        turnOrders.add(order);
    }

    @Override
    public void clear() {
        memory.clear();
        delivery.clear(messageQueue);
        turnOrders.clear();
        this.systemMessage = null; // TODO test needed - AI forgot this reset case
    }

    /**
     * 1. System-Messages nur am Anfang erlaubt
     * 2. Tool-Messages NUR nach Assistant-Messages MIT tool_calls erlaubt
     * 3. Rollen müssen alternieren: user/assistant/user/assistant
     * 4. Nach User/System darf KEIN Tool kommen!
     */
    public void addMessage(ChatMessage message) {
        memory.add(message);
    }

    @Override
    public ToolService getToolService() {
        return toolService;
    }

    @Override
    public List<ChatMessage> buildStaticMessages(AiMonitor monitor) {
        // Runs outside a turn too (compact tooling) — the 📋 Loading lines still belong to us.
        var messages = new ArrayList<ChatMessage>();
        messages.add(SystemMessage.from(buildSystemPrompt(stamped(monitor))));
        return messages;
    }

    /**
     * Builds the full system prompt by appending the rendered persistent context items
     * (body-only) to the agent's base system prompt, plus the harness-block format info
     * ({@link TaggedInput#INFO}) exactly once (R-TR-6) — every agent can see tagged blocks.
     * Cached until invalidated (e.g. after compact).
     */
    private String buildSystemPrompt(AiMonitor monitor) {
        if (systemMessage != null) return systemMessage;

        var prompt = getSystemPrompt();
        if (staticContext != null) {
            for (var item : staticContext) {
                var rendered = item.render();
                if (rendered != null) {
                    if (StringUtil.hasValue(item.label())) {
                        monitor.onTool("📋 Loading " + item.label() + " (" + getName() + ")");
                    }
                    prompt = prompt + System.lineSeparator() + System.lineSeparator() + rendered.body();
                }
            }
        }
        prompt = prompt + System.lineSeparator() + System.lineSeparator() + TaggedInput.INFO;
        this.systemMessage = prompt;
        return prompt;
    }
}
