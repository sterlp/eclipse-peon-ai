package org.sterl.llmpeon.parts;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.core.runtime.preferences.IEclipsePreferences.IPreferenceChangeListener;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.e4.ui.di.Focus;
import org.eclipse.e4.ui.model.application.MApplication;
import org.eclipse.e4.ui.model.application.commands.MCommand;
import org.eclipse.e4.ui.model.application.ui.basic.MPart;
import org.eclipse.e4.ui.model.application.ui.menu.MHandledToolItem;
import org.eclipse.e4.ui.model.application.ui.menu.MMenuFactory;
import org.eclipse.e4.ui.model.application.ui.menu.MToolItem;
import org.eclipse.e4.ui.model.application.ui.menu.MToolBar;
import org.eclipse.e4.ui.services.IServiceConstants;
import org.eclipse.jdt.core.IClassFile;
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.IType;
import org.eclipse.jface.text.ITextSelection;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.ui.IWorkingSet;
import org.sterl.llmpeon.agent.AgentModelSelection;
import org.sterl.llmpeon.agent.AiAgent;
import org.sterl.llmpeon.agent.AiAgentStatusModel;
import org.sterl.llmpeon.compact.CompactFeedback;
import org.sterl.llmpeon.model.CompactResult;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.command.SlashCommandResolver;
import org.sterl.llmpeon.command.SlashCommandResolver.SlashResult;
import org.sterl.llmpeon.queuedmessages.OverrideMessageResolver;
import org.sterl.llmpeon.context.SimpleContextItem;
import org.sterl.llmpeon.exception.ExceptionUtil;
import org.sterl.llmpeon.memory.AgentErrorMemory;
import org.sterl.llmpeon.parts.ai.PeonAiService;
import org.sterl.llmpeon.parts.config.EclipseLlmConfigStore;
import org.sterl.llmpeon.parts.config.LlmPreferenceInitializer;
import org.sterl.llmpeon.parts.config.McpPreferenceInitializer;
import org.sterl.llmpeon.parts.config.VoicePreferenceInitializer;
import org.sterl.llmpeon.parts.config.widgets.ModelComboWidget;
import org.sterl.llmpeon.parts.log.EclipseSlf4jLogger;
import org.sterl.llmpeon.parts.monitor.EclipseAiMonitor;
import org.sterl.llmpeon.parts.shared.EclipseUiUtil;
import org.sterl.llmpeon.parts.shared.EclipseUtil;
import org.sterl.llmpeon.parts.shared.ImageUtil;
import org.sterl.llmpeon.parts.widget.ActionsBarWidget;
import org.sterl.llmpeon.parts.widget.ChatMarkdownWidget;
import org.sterl.llmpeon.parts.widget.HeaderBarWidget;
import org.sterl.llmpeon.parts.widget.AgentMemoryDialog;
import org.sterl.llmpeon.parts.widget.StatusLineWidget;
import org.sterl.llmpeon.parts.widget.StatusLineWidget.SkillMenuSelection;
import org.sterl.llmpeon.parts.widget.UserInputWidget;
import org.sterl.llmpeon.parts.widget.UserQuestionResponseWidget;
import org.sterl.llmpeon.prompt.model.SimplePromptFile;
import org.sterl.llmpeon.shared.OnPartialAiResponse;
import org.sterl.llmpeon.shared.SimpleDiff;
import org.sterl.llmpeon.shared.StringUtil;
import org.sterl.llmpeon.skill.SkillSource;
import org.sterl.llmpeon.tool.model.SimpleMessage;
import org.sterl.llmpeon.tool.model.SimpleMessage.Type;
import org.sterl.llmpeon.parts.shell.ShellApprovalService;
import org.sterl.llmpeon.voice.VoiceConfig;
import org.sterl.llmpeon.voice.VoiceInputService;

import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import jakarta.annotation.Nullable;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.inject.Inject;
import jakarta.inject.Named;

public class AIChatView implements EclipseAiMonitor {

    private static final ILog LOG = Platform.getLog(AIChatView.class);

    /** R-UI3: minimum chat viewport kept visible while a question is shown — the question
     *  message itself must stay readable above the answer widget. */
    private static final int CHAT_MIN_RESERVE_PX = 100;

    private static final String AGENT_MEMORY_TOOL_ITEM_ID = "org.sterl.llmpeon.toolbar.chat.agentMemory";
    private static final String AGENT_MEMORY_COMMAND_ID = "org.sterl.llmpeon.command.showAgentMemory";

    // Declared first so the aiService field initializer lambdas can capture them
    // without violating the Java forward-reference restriction.
    // All are null until @PostConstruct runs; the lambdas are only ever invoked after that.
    private volatile Composite parent;
    private ActionsBarWidget actionsBar;
    private StatusLineWidget statusLine;

    /** The view's e4 part; its toolbar renders in the tab row. */
    @Inject
    @org.eclipse.e4.core.di.annotations.Optional
    private MPart part;

    @Inject
    @org.eclipse.e4.core.di.annotations.Optional
    private MApplication application;

    private final PeonAiService aiService = new PeonAiService(
        this::doSendMessage,
        file -> EclipseUtil.runInUiThread(parent, () -> EclipseUtil.openInEditor(file)),
        connected -> {
            if (parent == null || parent.isDisposed()) return;
            parent.getDisplay().asyncExec(() -> {
                if (!parent.isDisposed()) refreshMcpToggleFromRawIntent();
            });
        },
        () -> EclipseUtil.runInUiThread(parent, this::refreshAgentUI),
        LlmPreferenceInitializer.buildWithDefaults().build(),
        this::showQuestion
    );

    /** R-TC-9: shell-approval wiring — autonomy is evaluated per shell call (R-TC-7),
     *  so an agent switch needs no provider refresh. */
    private final ShellApprovalService shellApproval = new ShellApprovalService(
        aiService.getSharedToolService(), this::showQuestion, aiService::getActiveAgent);

    private final AtomicReference<IProgressMonitor> monitorRef = new AtomicReference<>(new NullProgressMonitor());
    /** R-ST1: submitted-but-unfinished turn jobs. Submit increments (UI thread, pre-schedule),
     *  the finally's UI-runnable decrements — commit (reset+unlock) belongs to the LAST finisher. */
    private final AtomicInteger inFlightTurns = new AtomicInteger();
    private final VoiceInputService voiceService = new VoiceInputService();

    private volatile boolean recording = false;

    private HeaderBarWidget headerBar;

    private volatile LlmConfig lastAppliedConfig = null;

    private ChatMarkdownWidget chatHistory;
    private Composite inputBlock;
    private UserInputWidget chatInput;
    private UserQuestionResponseWidget questionWidget;

    private final IPreferenceChangeListener prefListener = event -> {
        EclipseUtil.runInUiThread(parent, this::applyConfig);
    };

    /**
     * Installs this view as the receiver of the MCP problem text before any config is applied: the
     * constructor runs ahead of {@code @PostConstruct}, so no connect or login failure can happen
     * unobserved (R-MCP6, org.sterl.llmpeon.core/docs/mcp-architektur.md:48-62).
     */
    public AIChatView() {
        aiService.setMcpProblemHandler(this::onMcpProblem);
    }

    /**
     * Emission arrives on a service Job thread while the service holds its transitionLock, so this
     * must never run UI work synchronously — not even when the caller already is the UI thread.
     */
    private void onMcpProblem(String message) {
        if (message == null) return;
        var host = parent;
        if (host == null || host.isDisposed()) return;
        host.getDisplay().asyncExec(() -> {
            if (host.isDisposed()) return;
            onChatResponse(new SimpleMessage(Type.PROBLEM, message));
        });
    }

    @PostConstruct
    public void createPartControl(Composite parent) {
        this.parent = parent;
        ensureChatToolbar();
        // No gap between header and chat history — they read as one surface.
        GridLayout rootLayout = new GridLayout(1, false);
        rootLayout.verticalSpacing = 0;
        parent.setLayout(rootLayout);

        headerBar = new HeaderBarWidget(parent, SWT.NONE,
                () -> aiService.getActiveAgent().getName(),
                aiService::getToolStatus,
                aiService::getStatusAgents,
                this::doCompressAgent,
                () -> inFlightTurns.get() > 0,
                enabled -> chatHistory.setScrollLocked(enabled));
        headerBar.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        // R-CG-8: the service fires from its Job thread — hop to the UI thread, then render.
        aiService.setCodegraphStateListener(state -> EclipseUtil.runInUiThread(parent,
                () -> headerBar.setCodegraphState(state)));
        headerBar.setCodegraphState(aiService.getCodegraphConnectionService().state());

        // Borderless — a border's top edge would read as a divider against the flush header.
        chatHistory = new ChatMarkdownWidget(parent, SWT.NONE);
        chatHistory.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));

        // inputBlock carries the single outer border for the entire input area (sections 2+3+4).
        // No background manipulation needed — SWT native widgets render their own correct backgrounds.
        inputBlock = new Composite(parent, SWT.BORDER);
        GridLayout inputBlockLayout = new GridLayout(1, false);
        inputBlockLayout.marginWidth = 0;
        inputBlockLayout.marginHeight = 0;
        inputBlockLayout.verticalSpacing = 0;
        inputBlock.setLayout(inputBlockLayout);
        // Restore the gap above the input block only (root verticalSpacing is 0).
        GridData inputBlockData = new GridData(SWT.FILL, SWT.BOTTOM, true, false);
        inputBlockData.verticalIndent = 5;
        inputBlock.setLayoutData(inputBlockData);

        chatInput = new UserInputWidget(inputBlock, SWT.NONE,
            this::doSendMessage,
            () -> getIProgressMonitor().setCanceled(true),
            this::onMicClick);
        chatInput.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        questionWidget = new UserQuestionResponseWidget(inputBlock, SWT.NONE, this::hideQuestion);
        GridData qgd = new GridData(SWT.FILL, SWT.CENTER, true, false);
        qgd.exclude = true;
        questionWidget.setLayoutData(qgd);
        questionWidget.setVisible(false);

        actionsBar = new ActionsBarWidget(inputBlock, SWT.NONE,
            this::onClear,
            this::onHandoff,
            this::onAgentChange,
            this::modelFetchSnapshot,
            this::onModelChange,
            this::doCompactAgent,
            this::refreshChat
        );

        statusLine = new StatusLineWidget(inputBlock, SWT.NONE,
            this::onPinChange,
            this::onSkillsToggle,
            enabled -> aiService.getMcpConnectionService().toggle(enabled)
        );

        statusLine.setSkillsMenuHandler(
            () -> aiService.getSkillService().getAllLoadedSkills(),
            this::onSkillMenuSelection
        );

        // R-UI3: fit-based cap source for the question widget's answer area (lazy supplier —
        // it only reads fields at call time, so the constructor order above does not matter).
        questionWidget.setMaxHeightSupplier(this::answerAreaFitHeight);

        applyConfig(); // R-ML5: also shows the active agent's model and fetches its list
        refreshChat();

        var prefs = InstanceScope.INSTANCE.getNode(PeonConstants.PLUGIN_ID);
        prefs.addPreferenceChangeListener(prefListener);
        updateSelectedProject(EclipseUtil.firstOpenOrSelectedProject());

        chatInput.enableSlashCommands(() -> {
            var result = new ArrayList<SimplePromptFile>();
            result.addAll(aiService.getCommandService().getCommands());
            result.addAll(aiService.getSkillService().getSkills());
            return result;
        });
    }

    private void onClear() {
        aiService.clear();
        chatHistory.clear();
        actionsBar.updateCompact(0, aiService.getConfig().getAutoCompactAfter());
        headerBar.refreshRoster(); // reflect cleared token counts in the agent header
    }

    @PreDestroy
    public void dispose() {
        aiService.setMcpProblemHandler(null);
        if (questionWidget != null) questionWidget.cancelSilently();
        InstanceScope.INSTANCE.getNode(PeonConstants.PLUGIN_ID).removePreferenceChangeListener(prefListener);
        aiService.disconnectMcp();
        voiceService.close();
    }

    @Focus
    public void setFocus() {
        if (questionWidget != null && questionWidget.isVisible()) questionWidget.setFocus();
        else if (chatInput != null) chatInput.setFocus();
    }

    public void openAgentMemoryDialog() {
        if (parent == null || parent.isDisposed()) return;
        var memory = aiService.getWorkspaceMemoryTool();
        AgentMemoryDialog.open(parent.getShell(), memory::guidelines, memory::forgetSlot);
    }

    private void ensureChatToolbar() {
        if (part == null) return;
        boolean dark = EclipseUiUtil.DARK_THEME_NAME.equals(EclipseUiUtil.resolveTheme());
        MToolBar toolbar = part.getToolbar();
        if (toolbar == null) {
            toolbar = MMenuFactory.INSTANCE.createToolBar();
            toolbar.setElementId("org.sterl.llmpeon.toolbar.chat");
        }
        var children = toolbar.getChildren();
        if (children.isEmpty()) {
            MHandledToolItem item = createAgentMemoryToolItem(dark);
            if (item == null) return;
            children.add(item);
            part.setToolbar(toolbar);
        } else {
            children.stream()
                    .filter(MToolItem.class::isInstance)
                    .map(MToolItem.class::cast)
                    .filter(item -> AGENT_MEMORY_TOOL_ITEM_ID.equals(item.getElementId()))
                    .findFirst()
                    .ifPresent(item -> item.setIconURI(dark ? ImageUtil.BRAIN_DARK : ImageUtil.BRAIN));
        }
    }

    private MHandledToolItem createAgentMemoryToolItem(boolean dark) {
        MCommand command = application == null ? null : application.getCommand(AGENT_MEMORY_COMMAND_ID);
        if (command == null) {
            LOG.error("Command " + AGENT_MEMORY_COMMAND_ID
                    + " not found in the application model — the agent-memory toolbar button is skipped");
            return null;
        }
        MHandledToolItem item = MMenuFactory.INSTANCE.createHandledToolItem();
        item.setElementId(AGENT_MEMORY_TOOL_ITEM_ID);
        item.setLabel("");
        item.setIconURI(dark ? ImageUtil.BRAIN_DARK : ImageUtil.BRAIN);
        item.setTooltip("Show what the agent remembers (Agent Memory)");
        item.setCommand(command);
        return item;
    }

    // -------------------------------------------------------------------------
    // Eclipse selection injection
    // -------------------------------------------------------------------------

    @Inject
    @org.eclipse.e4.core.di.annotations.Optional
    public void onSelection(@Named(IServiceConstants.ACTIVE_SELECTION) ISelection s) {
        if (s == null || s.isEmpty()) onSelection((Object)null);
        else if (s instanceof IStructuredSelection iss) {
            if (iss.size() == 1) onSelection(iss.getFirstElement());
            else onSelection(iss.toArray());
        }
    }

    @Inject
    @org.eclipse.e4.core.di.annotations.Optional
    public void onTextSelection(@Named(IServiceConstants.ACTIVE_SELECTION) ITextSelection ts) {
        applyTextSelection(ts);
    }

    /**
     * Applies a text selection event (UI thread): the open file becomes the selected resource
     * first — a file switch clears the previous selection — then the selection itself is set.
     */
    private void applyTextSelection(ITextSelection ts) {
        var uc = aiService.getUserContext();
        boolean changed = false;
        if (parent == null || parent.isDisposed()) return;
        // R-SEL-2: open file = known resource (UI-thread path of EclipseUtil.getOpenFile)
        changed |= uc.setSelectedResource(EclipseUtil.getOpenFile().orElse(null));
        changed |= uc.setTextSelection(ts); 
        if (changed) EclipseUtil.runInUiThread(parent, this::refreshStatusLine);
    }

    @Inject
    @org.eclipse.e4.core.di.annotations.Optional
    public void onSelection(@Named(IServiceConstants.ACTIVE_SELECTION) Object o) {
        if (o instanceof ITextSelection ts) {
            applyTextSelection(ts);
            return;
        }
        if (parent == null || parent.isDisposed()) return;

        var selectionElement = EclipseUtil.selectionElement(o).orElse(null);
        // R-SEL-4: a type selection wins — it must be detected BEFORE resolveResource, which
        // would resolve a source IType to its .java file and kill the type. Resource and
        // project stay untouched on a type event.
        if (selectionElement instanceof IType || selectionElement instanceof IClassFile) {
            if (aiService.getUserContext().setJavaType((IJavaElement) selectionElement))
                EclipseUtil.runInUiThread(parent, this::refreshStatusLine);
            return;
        }
        var selection = EclipseUtil.resolveResource(selectionElement).orElse(null);
        if (selection == null && selectionElement != null && !(selectionElement instanceof IWorkingSet)
                && !selectionElement.getClass().getName().equals("org.eclipse.ui.internal.views.log.LogEntry")
                && aiService.getConfig().isDebugMode()) {
            LOG.info("Unknown resource type selected " + selectionElement.getClass());
        }
        if (aiService.getUserContext().setSelectedResource(selection)) {
            EclipseUtil.runInUiThread(parent, this::refreshStatusLine);
        }
        EclipseUtil.resolveProject(selection).ifPresent(this::updateSelectedProject);
    }

    private void updateSelectedProject(IProject project) {
        // the guard is not dead: EclipseUtil.firstOpenOrSelectedProject() hands out null on a
        // workspace without an open project — the selection path can no longer do so
        if (project != null && !aiService.getUserContext().isProjectPinned()) {
            var changed = aiService.setProject(project);
            if (changed) refreshStatusLine();
        }
    }

    @Inject
    @org.eclipse.e4.core.di.annotations.Optional
    public void onSelection(@Named(IServiceConstants.ACTIVE_SELECTION) Object[] selectedObjects) {
        if (selectedObjects != null && selectedObjects.length > 0) {
            onSelection(selectedObjects[0]);
        }
    }

    // -------------------------------------------------------------------------
    // EclipseAiMonitor
    // -------------------------------------------------------------------------
    // TODO monitor bug/limit we don't see here the agent itself ...
    @Override
    public void onChatMessage(int iteration, ChatRequest.Builder request) {
        // First loop callback where the agent's working flag is already true — light up the 🟢.
        EclipseUtil.runInUiThread(parent, () -> {
            headerBar.refreshRoster();
            chatHistory.updateLiveResponse("waiting for AI...", 0, null);
            monitorRef.get().setTaskName("waiting for AI...");
        });
    }

    @Override
    public void onChatResponse(SimpleMessage m) {
        EclipseUtil.runInUiThread(parent, () -> {
            var ai = aiService.getActiveAgent();

            if (m.role() == Type.TOOL) {
                chatHistory.updateLiveResponse(m.message(), 0, "");
                monitorRef.get().setTaskName(m.message());
            }

            chatHistory.appendMessage(m);
            headerBar.refreshRoster();
            // TODO makes only sense if it is the current agent?
            actionsBar.updateCompact(ai.getMemory().getTotalTokenUsed(), aiService.getConfig().getAutoCompactAfter());
        });
    }

    /**
     * R-CT-7: the only chat-rebuild trigger. The decision is core policy in
     * {@code CompactFeedback.resetsChat}; the event arrives on the compact's Job/turn thread, so
     * even the active-agent read belongs in the UI runnable. Core fires it only after the turn's
     * message entered the memory, so the rebuild cannot swallow it.
     */
    @Override
    public void onCompactCompleted(String agentName, CompactResult result) {
        EclipseUtil.runInUiThread(parent, () -> {
            var active = aiService.getActiveAgent();
            if (CompactFeedback.resetsChat(result, agentName, active == null ? null : active.getName())) {
                refreshChat();
            }
        });
    }

    @Override
    public void onCallCompleted(dev.langchain4j.model.chat.response.ChatResponse response, Duration duration) {
        EclipseUtil.runInUiThread(parent, this::refreshStatusLine);
    }

    @Override
    public void onTokenUsage(dev.langchain4j.model.output.TokenUsage usage) {
        EclipseUtil.runInUiThread(parent, () -> {
            headerBar.addTokenUsage(usage);
            headerBar.refreshRoster();
        });
    }

    @Override
    public void onStreamingChunk(OnPartialAiResponse r) {
        if (parent.isDisposed()) return;
        EclipseUtil.runInUiThread(parent, () -> chatHistory.onStreamingChunk(r));
    }

    @Override
    public void onFileUpdate(AiFileUpdate update) {
        if (parent.isDisposed()) return;
        var diff = SimpleDiff.unifiedDiff(update.file(), update.oldContent(), update.newContent());
        EclipseUtil.runInUiThread(parent, () -> {
            if (diff.startsWith("--- a/")) chatHistory.showDiff(diff);
            else if (!diff.isEmpty()) chatHistory.appendMessage(new SimpleMessage(Type.TOOL, diff));
        });
    }

    @Override
    public IProgressMonitor getIProgressMonitor() {
        return IProgressMonitor.nullSafe(monitorRef.get());
    }

    @Override
    public boolean isCanceled() {
        return getIProgressMonitor().isCanceled();
    }

    // -------------------------------------------------------------------------
    // UI refresh
    // -------------------------------------------------------------------------

    // TODO: DOUBLE CHECK if refreshStatusLine and refreshChat are 2 methods!
    /** call in UI thread */
    public void refreshStatusLine() {
        if (statusLine == null) return;
        if (actionsBar == null) return;

        var skills = aiService.getSkillService().getSkills();
        statusLine.update(
            skills.size(),
            (int) skills.stream().filter(s -> s.getSource() == SkillSource.PROJECT).count(),
            aiService.getProject(),
            aiService.getUserContext().getSelectedFile()
        );

        var ai = aiService.getActiveAgent();
        actionsBar.updateCompact(ai.getMemory().getTotalTokenUsed(), aiService.getConfig().getAutoCompactAfter());
    }

    /**
     * clears the chat history and rebuilds it.
     * Also calls refresh refreshStatusLine.
     * 
     * call in UI thread
     */
    private void refreshChat() {
        var memory = aiService.getActiveAgent().getMemory();
        chatHistory.clear();
        memory.forEach(chatHistory::appendMessage);
        refreshStatusLine();
        if (aiService.getActiveAgent().isWorking()) chatHistory.updateLiveResponseInUIThread("waiting for AI...", 0, null);
    }

    // -------------------------------------------------------------------------
    // Config / model loading
    // -------------------------------------------------------------------------

    /** Refresh agent combo and status after a config reload. */
    private void refreshAgentUI() {
        actionsBar.setAgents(aiService.getAgents());
        actionsBar.updateModeUI(aiService.getActiveAgent());
        refreshModelSelector();
        refreshChat();
    }

    /** R-ML5: the model selector shows the effective model of the active agent (+ its list connection). */
    private void refreshModelSelector() {
        actionsBar.showModel(aiService.getActiveModelSelection());
        actionsBar.fetchModels(); // cached per connection identity — refetches only for a new connection
    }

    /** R-ML5 BDD 9 / R-ML1: the active agent's connection, built from the live settings at fetch time. */
    private ModelComboWidget.FetchSnapshot modelFetchSnapshot() {
        var live = LlmPreferenceInitializer.buildWithDefaults();
        return ModelComboWidget.snapshotFor(live, AgentModelSelection.connectionRecord(aiService.getActiveAgent(), live));
    }

    private void applyConfig() {
        var config = LlmPreferenceInitializer.buildWithDefaults();
        EclipseSlf4jLogger.setDebug(config.isDebugMode());
        // ensure we set the voice config as we break later ...
        chatInput.setVoiceInputVisible(VoicePreferenceInitializer.buildWithDefaults().enabled());
        chatHistory.setShowRealtimeAiResponse(config.isShowRealtimeAiResponse());

        // MCP is applied on every preference change, INDEPENDENTLY of the LlmConfig gate below —
        // otherwise an MCP-only change (LlmConfig unchanged) would never reconnect (R-MCP1).
        applyMcpConfig();

        // Shell-Confirmation is applied on every preference change, INDEPENDENTLY of the LlmConfig
        // gate below — LlmConfig no longer carries the shell pref (clean break), so a shell-only
        // change would early-return otherwise (same pattern as applyMcpConfig, R-MCP1).
        shellApproval.applyConfiguration();

        // The same preference node carries UI state (llm.activeAgent), so a change event is not a
        // config change — the entry belongs where the config is really applied, not on every event.
        if (lastAppliedConfig != null && lastAppliedConfig.equals(config)) return;
        LOG.info("Set new config " + config);
        lastAppliedConfig = config;
        aiService.updateConfig(config);

        actionsBar.setAgents(aiService.getAgents());
        actionsBar.updateModeUI(aiService.getActiveAgent());
        refreshModelSelector();
        refreshStatusLine();
    }

    private void refreshMcpToggleFromRawIntent() {
        var servers = McpPreferenceInitializer.loadServers();
        boolean hasServers = !servers.isEmpty();
        statusLine.setMcpAvailable(hasServers);
        statusLine.setMcpEnabled(hasServers && McpPreferenceInitializer.isMcpEnabled());
    }

    private void applyMcpConfig() {
        refreshMcpToggleFromRawIntent();
        aiService.applyMcpConfig();
    }

    // -------------------------------------------------------------------------
    // Actions
    // -------------------------------------------------------------------------

    private void onAgentChange(AiAgent mode) {
        // R-ML5 BDD 10: a typed, unconfirmed model belongs to the PREVIOUS agent — save it before
        // the switch. The save may re-apply the config (pref listener → agents rebuilt), so the
        // new agent is resolved by name afterwards.
        actionsBar.commitPendingModel();
        aiService.setActiveAgent(mode.getName());
        actionsBar.updateModeUI(aiService.getActiveAgent());
        refreshModelSelector();

        // The header status widget pulls the new agent's team live on the next refresh — nothing to
        // reset here (the old onSubAgent chip state is gone; the widget holds no per-agent state).
        headerBar.refreshRoster();

        // Show scaffold tutorial on first activation
        var tutorial = aiService.getScaffoldTutorial();
        if (tutorial != null) {
            onChatResponse(new SimpleMessage(Type.AI, tutorial));
        }

        // Jon on an empty, undocumented workspace: greet + explain how he works (no docs/index.md yet)
        var poTutorial = aiService.getPoTutorial();
        if (poTutorial != null) {
            onChatResponse(new SimpleMessage(Type.AI, poTutorial));
        }

        refreshChat();
    }

    /** R-ML5: the chat's model selector saves for the active agent — Dev into the base, PO/Plan/Review
     *  into their slot (the pref listener re-applies the config), a custom agent into its AGENT.md.
     *  A failed save is reported in the chat, not thrown (UI callback); the selector then shows the
     *  stored state again. */
    private void onModelChange(String model) {
        try {
            aiService.saveActiveAgentModel(model,
                    new EclipseLlmConfigStore(InstanceScope.INSTANCE.getNode(PeonConstants.PLUGIN_ID)));
        } catch (RuntimeException e) {
            onChatResponse(new SimpleMessage(Type.PROBLEM, "Failed to save the model '" + model + "' for "
                    + aiService.getActiveAgent().getName() + ": " + ExceptionUtil.unwrap(e).getMessage()));
        }
        refreshModelSelector();
    }

    private void onHandoff() {
        if (aiService.onHandoff()) {
            AiAgent agent = aiService.getActiveAgent();
            actionsBar.updateModeUI(agent);
            refreshModelSelector();
            this.refreshChat();
            doSendMessage();
        } else {
            onChatResponse(new SimpleMessage(Type.PROBLEM, "Plan or Agent '" + aiService.getActiveAgent().handoverTo() + "' missing ..."));
        }
    }

    private void doCompactAgent() {
        var active = aiService.getActiveAgent();
        if (active.getMemory().size() < 3) return;
        inFlightTurns.incrementAndGet();
        LOG.info("turn submit (compress): agent=" + active.getName() + " in-flight=" + inFlightTurns.get());
        lockWhileWorking(true);
        Job.create("Compact " + active.getName() , monitor -> {
            monitorRef.set(monitor);
            Exception ex = null;
            CompactResult result = null; // captured before the finally's monitorRef reset (async-state safety)
            try {
                // the chat rebuild for the active agent comes from onCompactCompleted (R-CT-7)
                result = active.compact(this, null);
            } catch (Exception e) {
                ex = handleChatException(e);
            } finally {
                handleDoneChatResponse(active, active.getName(), null, monitor, ex);
            }
            // same status line as the per-slave button (R-CIB-6: one behaviour, one implementation)
            return PeonConstants.status(AiAgentStatusModel.compactResult(result, active.getName()), ex);
        }).schedule();
    }

    /** Per-slave compact from the header roster: compresses exactly the clicked slave (R18 — no
     *  cascade). Job mechanics mirror {@link #doCompressContext}, but the chat is NOT rebuilt: the
     *  summary lives in the slave's memory, not the active agent's, so {@code onCompactCompleted}
     *  (R-CT-7) keeps its reset for the active agent only. Only the roster refreshes (context size
     *  visibly drops); the R16 skip (< 3 messages) surfaces as "Nothing to compact" instead of a
     *  silent no-op. */
    private void doCompressAgent(AiAgent slave) {
        if (slave.isWorking() || inFlightTurns.get() > 0) return; // defensive — buttons are disabled
        inFlightTurns.incrementAndGet();
        LOG.info("turn submit (slave compact): agent=" + slave.getName() + " in-flight=" + inFlightTurns.get());
        lockWhileWorking(true);
        Job.create("Compact " + slave.getName(), monitor -> {
            monitorRef.set(monitor);
            Exception ex = null;
            CompactResult result = null; // captured before the finally's monitorRef reset (async-state safety)
            try {
                result = slave.compact(this, null);
                // no chat rebuild for a slave (R-CT-7) — the reset only fires for the active agent;
                // the roster refresh makes the context drop visible
                EclipseUtil.runInUiThread(parent, headerBar::refreshRoster); // context size visibly drops
            } catch (Exception e) {
                ex = handleChatException(e);
            } finally {
                handleDoneChatResponse(slave, slave.getName(), null, monitor, ex);
            }
            return PeonConstants.status(AiAgentStatusModel.compactResult(result, slave.getName()), ex);
        }).schedule();
    }

    private sealed interface SendDecision {
        record Skip() implements SendDecision {}
        record Submit(String messageOrNull) implements SendDecision {}
    }

    private void doSendMessage() {
        if (StringUtil.hasNoValue(aiService.getActiveModel())) {
            chatHistory.appendMessage(new SimpleMessage(Type.PROBLEM, "No model configured — open Window > Preferences > Peon AI"));
            return;
        }

        var active = aiService.getActiveAgent();
        final var text = StringUtil.strip(chatInput.getText().trim());
        if (StringUtil.hasNoValue(text) && active.getMemory().size() == 0) return;

        String messageToSend = null;

        if (StringUtil.hasValue(text)) {
            var decision = resolveOutgoingMessage(text, active);
            if (decision instanceof SendDecision.Skip) return;
            messageToSend = ((SendDecision.Submit) decision).messageOrNull();
        } else if (active.isWorking()) {
            return;
        }

        submitAiJob(messageToSend);
    }

    private SendDecision resolveOutgoingMessage(String text, AiAgent active) {
        // Rule 8: while the agent works, a leading ! goes to the urgent lane of the agent's queue —
        // no memory write, no "Noted" echo; a lone ! (blank) is a silent no-op.
        var override = new OverrideMessageResolver().resolve(text, active.isWorking(),
                aiService.getCommandService(), aiService.getSkillService());
        if (override.isPresent()) {
            var urgentText = override.get().text();
            if (StringUtil.hasValue(urgentText)) {
                active.queueUrgentMessage(urgentText);
                chatHistory.appendMessage(new SimpleMessage(Type.USER, urgentText));
            }
            chatInput.clearText();
            chatInput.dismissSlashMenu();
            return new SendDecision.Skip();
        }
        var resolver = new SlashCommandResolver();
        var result = resolver.resolve(text, aiService.getCommandService(), aiService.getSkillService());

        String trailing;
        if (result.isPresent()) {
            SlashResult r = result.get();
            var label = r.isSkill() ? "Using 🧩: " + r.name() : "Using 🪄: " + r.name();
            active.addOneTimeOrder(new SimpleContextItem(label, r.body()).render());
            chatHistory.appendMessage(new SimpleMessage(Type.TOOL, label));
            trailing = StringUtil.hasValue(r.trailingText()) ? r.trailingText() : null;
            if (trailing != null) {
                chatHistory.appendMessage(new SimpleMessage(Type.USER, trailing));
            }
            chatInput.dismissSlashMenu();
        } else {
            trailing = text;
            chatHistory.appendMessage(new SimpleMessage(Type.USER, text));
        }
        chatInput.clearText();

        // TODO can we move this to the chat service?
        if (active.isWorking()) {
            if (trailing != null) {
                boolean isNewEntry = active.queueMessage(trailing); // delegates to agent's queue
                if (isNewEntry) {
                    chatHistory.appendMessage(new SimpleMessage(Type.AI,
                            "Noted, I will respond as soon as I finished..."));
                }
                chatHistory.updateLiveResponse("Noted user message ...", 0, "");
            }
            return new SendDecision.Skip();
        }
        return new SendDecision.Submit(trailing);
    }

    private void submitAiJob(String messageToSend) {
        final var agent = aiService.getActiveAgent();
        inFlightTurns.incrementAndGet();
        LOG.info("turn submit: agent=" + agent.getName() + " in-flight=" + inFlightTurns.get());
        lockWhileWorking(true);
        Job.create("AI request", monitor -> {
            monitor.beginTask(agent.getName() + " is working ...", 100);
            monitorRef.set(monitor);
            Exception ex = null;
            ChatResponse cr = null;
            try {
                cr = aiService.call(messageToSend, this);
            } catch (Exception e) {
                ex = handleChatException(e);
                AgentErrorMemory.recordIfTerminal(agent.getMemory(), e);
            } finally {
                handleDoneChatResponse(null, agent.getName(), cr, monitor, ex);
            }
            return PeonConstants.status("Peon AI\n" + aiService.getConfig(), ex);
        }).schedule();
    }

    private void handleDoneChatResponse(@Nullable AiAgent compactedAgent, String agentName,
            @Nullable ChatResponse cr, IProgressMonitor monitor, Exception ex) {
        if (aiService.getConfig().isDebugMode()) {
            LOG.info("Chatreponse for " + agentName + ": " + (cr == null ? "null" : cr.aiMessage()));
        }
        monitor.done();
        // R-ST1: the commit decision lives INSIDE the UI runnable — UI-thread-serialized with
        // the submits. A stale finally (newer run in flight) must touch neither monitorRef
        // nor the lock. (IST reset the monitorRef on the job thread — that was the clobber.)
        EclipseUtil.runInUiThread(parent, () -> {
            int remaining = inFlightTurns.decrementAndGet();
            if (remaining < 0) {
                LOG.error("unbalanced in-flight turn counter: " + remaining + " — cleaning up");
                inFlightTurns.set(0);
            }
            if (remaining <= 0) { // fail-open: UI must never stay stuck
                monitorRef.set(new NullProgressMonitor());
                lockWhileWorking(false);
                actionsBar.updateCompact(
                        aiService.getActiveAgent().getMemory().getTotalTokenUsed(),
                        aiService.getConfig().getAutoCompactAfter());

                // R-CT-3: compact finished and the user queued a message during it — submit the
                // follow-up in THIS runnable (same as the unlock, no window). Active agent only:
                // a slave compact's queue is not fed by the UI; an agent switch mid-compact leaves
                // the queue to the old agent's next turn. Fires on every job end (D6) — ex is irrelevant.
                if (compactedAgent != null
                        && compactedAgent == aiService.getActiveAgent()
                        && compactedAgent.getQueuedMessageCount() > 0) {
                    LOG.info("compact follow-up: agent=" + agentName
                            + " queued=" + compactedAgent.getQueuedMessageCount());
                    submitAiJob(null);
                }

                // Queue drain on abort is handled in core by AbstractAgent.handleAbortAndDrain() — ADR-0017
                LOG.info("turn done: agent=" + agentName + " reset committed (in-flight " + (remaining + 1) + "->" + remaining + ")");
            } else {
                // a newer run owns lock + monitorRef — touch nothing
                LOG.info("turn finally skipped (newer run in flight): agent=" + agentName + " in-flight " + (remaining + 1) + "->" + remaining);
            }
        });
    }

    private Exception handleChatException(Exception e) {
        if (e == null) return null;
        if (isCanceled()) return null;
        if (ExceptionUtil.isCanceled(e)) {
            return null;
        }
        if (ExceptionUtil.isRateLimit(e)) {
            onChatResponse(new SimpleMessage(Type.PROBLEM, "API rate limit! " + e.getMessage()));
            return null;
        }
        LOG.warn("Failed to call LLM " + aiService.getConfig(), e);
        if (aiService.getConfig().isDebugMode()) {
            aiService.getActiveAgent().getMemory().printMessages();
        }
        onChatResponse(new SimpleMessage(Type.PROBLEM, e.getMessage()));
        return e;
    }

    private void onPinChange(boolean pinned) {
        aiService.getUserContext().setProjectPinned(pinned);
        if (!pinned && aiService.getUserContext().getSelectedResource() != null) {
            EclipseUtil.resolveProject(aiService.getUserContext().getSelectedResource())
                    .ifPresent(project -> aiService.setProject(project));
        }
        statusLine.setPinned(pinned);
        refreshStatusLine();
    }

    private void lockWhileWorking(boolean value) {
        if (parent == null || parent.isDisposed()) return;
        actionsBar.lockWhileWorking(value);
        chatInput.isWorking(value);
        headerBar.refreshRoster(); // reflect work start/end (esp. clear the 🟢 on end)
        if (!value) chatHistory.hideLiveStatus();
        if (!value && questionWidget != null && questionWidget.isVisible()) {
            questionWidget.cancel();
        }
    }

    /**
     * R-UI3 fit-based cap source for the question widget: the height the question widget may
     * occupy while the fixed chrome (header, actions bar, status line) stays visible and at
     * least {@value #CHAT_MIN_RESERVE_PX} px of chat viewport remain for the question message.
     * Evaluated on every layout pass of the widget.
     *
     * <p>Sentinel contract: {@code -1} means <em>not measured</em> — view or chrome widget disposed,
     * chrome not sized yet, client area not sized yet — and lets the widget apply its 40% cap alone.
     * Every value {@code >= 0} is a real budget, so this method clamps its own result: a window too
     * small for chrome + reserve yields {@code 0} = collapse the answer area, never a negative number
     * the widget could read as "no limit" and hand 40% of the view to the answers (R-UI3: text field +
     * Answer/Cancel stay visible at all times).</p>
     */
    private int answerAreaFitHeight() {
        if (parent == null || parent.isDisposed()) return -1;
        if (headerBar == null || headerBar.isDisposed()) return -1;
        if (actionsBar == null || actionsBar.isDisposed()) return -1;
        if (statusLine == null || statusLine.isDisposed()) return -1;
        int chrome = headerBar.getSize().y + actionsBar.getSize().y + statusLine.getSize().y;
        if (chrome <= 0) return -1;
        int available = parent.getClientArea().height;
        if (available <= 0) return -1;
        return Math.max(0, available - chrome - CHAT_MIN_RESERVE_PX);
    }

    private void showQuestion(String question, List<String> answers,
            java.util.function.Consumer<String> onAnswer) {
        EclipseUtil.runInUiThread(parent, () -> {
            chatHistory.hideLiveStatus();
            ((GridData) chatInput.getLayoutData()).exclude = true;
            chatInput.setVisible(false);
            ((GridData) questionWidget.getLayoutData()).exclude = false;
            questionWidget.setVisible(true);
            chatHistory.appendMessage(new SimpleMessage(Type.QUESTION, question));
            questionWidget.showQuestion(answers, a -> {
                chatHistory.appendMessage(new SimpleMessage(Type.USER, a));
                onAnswer.accept(a);
            });
            inputBlock.layout(true, true);
            inputBlock.getParent().layout(new Control[]{ inputBlock });
            // The question message scrolled to the bottom before the widget grew — the layout
            // shrunk the chat viewport since, so scroll again or the last lines are covered (R-UI1).
            chatHistory.scrollToBottom();
        });
    }

    private void hideQuestion() {
        ((GridData) chatInput.getLayoutData()).exclude = false;
        chatInput.setVisible(true);
        ((GridData) questionWidget.getLayoutData()).exclude = true;
        questionWidget.setVisible(false);
        questionWidget.hideQuestion();
        inputBlock.layout(true, true);
        inputBlock.getParent().layout(new Control[]{ inputBlock });
        // Restore live status — work is still in progress while user answered.
        chatHistory.updateLiveResponseInUIThread("waiting for AI...", 0, null);
    }

    private void onSkillsToggle(boolean enabled) {
        aiService.getSkillService().setEnabled(enabled);
    }

    private void onSkillMenuSelection(SkillMenuSelection selection) {
        if (selection.isAllSkills) {
            aiService.getSkillService().setAllSkillsEnabled(selection.enabled);
        } else {
            aiService.getSkillService().setSkillEnabled(selection.skillName, selection.enabled);
        }
        EclipseUtil.runInUiThread(parent, this::refreshStatusLine);
    }

    private void onMicClick() {
        if (!recording) {
            recording = true;
            chatInput.setRecording(true);
            try {
                VoiceConfig voice = VoicePreferenceInitializer.buildWithDefaults()
                        .resolve(aiService.getConfig());
                voiceService.startRecording(voice);
            } catch (Exception e) {
                recording = false;
                chatInput.setRecording(false);
                onChatResponse(new SimpleMessage(Type.PROBLEM, "Cannot open microphone: " + e.getMessage()));
            }
        } else {
            recording = false;
            chatInput.setRecording(false);
            Job.create("Transcribing audio", monitor -> {
                try {
                    String text = voiceService.stopAndTranscribe();
                    EclipseUtil.runInUiThread(parent, () -> {
                        chatInput.setText(text);
                        doSendMessage();
                    });
                } catch (Exception e) {
                    return PeonConstants.errorStatus("Transcription failed", e);
                }
                return PeonConstants.okStatus("Transcription finished.");
            }).schedule();
        }
    }
}
