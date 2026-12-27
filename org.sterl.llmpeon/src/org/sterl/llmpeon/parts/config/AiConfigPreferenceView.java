package org.sterl.llmpeon.parts.config;

import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.preference.BooleanFieldEditor;
import org.eclipse.jface.preference.ComboFieldEditor;
import org.eclipse.jface.preference.FieldEditorPreferencePage;
import org.eclipse.jface.preference.IntegerFieldEditor;
import org.eclipse.jface.preference.StringFieldEditor;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.program.Program;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Link;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPreferencePage;
import org.eclipse.ui.preferences.ScopedPreferenceStore;
import org.sterl.llmpeon.ai.AiProvider;
import org.sterl.llmpeon.ai.AgentModelConfig;
import org.sterl.llmpeon.ai.LlmConfigSaver;
import org.sterl.llmpeon.parts.PeonConstants;
import org.sterl.llmpeon.parts.tab.ChatTabs;
import org.sterl.llmpeon.parts.ai.PeonAiService;
import org.sterl.llmpeon.parts.config.widgets.ModelConfigWidget;
import org.sterl.llmpeon.parts.config.widgets.TitledGroup;
import org.sterl.llmpeon.parts.config.widgets.ToolPreviewDialog;
import org.sterl.llmpeon.shared.StringUtil;
import org.sterl.llmpeon.tool.ToolPolicy;

public class AiConfigPreferenceView extends FieldEditorPreferencePage implements IWorkbenchPreferencePage {

    private ModelConfigWidget modelConfigWidget;
    private Text toolsText;

    public AiConfigPreferenceView() {
        super(GRID);
        setPreferenceStore(new ScopedPreferenceStore(InstanceScope.INSTANCE, PeonConstants.PLUGIN_ID));
        setDescription("Configure the AI/LLM provider settings.");
    }

    @Override
    public void createFieldEditors() {
        // "Default for all agents" (R-DEF-9): the single owner of the base keys + dev slot
        // (ADR-0063). The connection fields (provider · URL · API key · model · think · temperature
        // · extra body) plus Ping live in the ModelConfigWidget: Ping and Reload read the widget's
        // live values, only OK/Apply persists.
        var group = new TitledGroup(getFieldEditorParent(), "Default for all agents");
        // The titled group's inner group is a single-column grid; the widget contract needs a 2-column grid.
        var grid = new Composite(group.getGroup(), SWT.NONE);
        grid.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        grid.setLayout(new GridLayout(2, false));
        modelConfigWidget = new ModelConfigWidget(grid, "base", LlmPreferenceInitializer::buildWithDefaults);
        modelConfigWidget.load(storeValues());
        modelConfigWidget.fetchModels();

        // Tools (R-ATC-4): the dev slot's raw CSV allowlist — dev only, no inheritance
        // (one key, one editor: ADR-0063). JFace Field-Editor label style (SWT.LEFT, no GridData).
        var toolsLabel = new Label(grid, SWT.LEFT);
        toolsLabel.setText("Tools (CSV, empty = all):");
        toolsText = new Text(grid, SWT.BORDER);
        toolsText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        toolsText.setText(StringUtil.stripToEmpty(LlmPreferenceInitializer.buildWithDefaults().toolAllowlist(AgentModelConfig.DEV)));
        addToolsPreviewButton(grid);

        addField(new IntegerFieldEditor(PeonConstants.PREF_TOKEN_WINDOW, "Auto compact after:", getFieldEditorParent()));
        addField(new IntegerFieldEditor(PeonConstants.PREF_MAX_TOOL_RESULT_CHARS,
                "Max tool result chars (0 = automatic):", getFieldEditorParent()));
        addField(new StringFieldEditor(PeonConstants.PREF_SEARXNG_URL,
                "SearXNG URL (empty = DuckDuckGo):", getFieldEditorParent()));

        addField(new BooleanFieldEditor(PeonConstants.PREF_SEND_THINKING_ENABLED,
                "Resend model thinking - needed by most LLMs like Qwen 3.x, Mistral, DeepSeek", getFieldEditorParent()));

        buildGithubLogin();

        addField(new BooleanFieldEditor(PeonConstants.PREF_DISK_TOOLS_ENABLED,
                "Enable Disk File Tools (outside Eclipse workspace)", getFieldEditorParent()));

        addField(new ComboFieldEditor(PeonConstants.PREF_SHELL_CONFIRMATION_ENABLED, "Shell Command Confirmation:",
                new String[][] { 
                    { "Not Required", "false" }, 
                    { "Always Required", "always" },
                    { "Except in Jon / autonomous mode", "not-autonomous" } 
                },
                getFieldEditorParent()));

        addField(new StringFieldEditor(PeonConstants.PREF_CONFIG_DIRECTORY, "Config directory:", 
                getFieldEditorParent()));

        Link link = new Link(getFieldEditorParent(), SWT.NONE);
        link.setText(
                "See <a href=\"https://peon-ai-4e.sterl.org/setup/configuration\">online configuration guide</a> for help.");
        GridData gd = new GridData(SWT.FILL, SWT.CENTER, true, false);
        gd.horizontalSpan = 2;
        link.setLayoutData(gd);
        link.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> Program.launch(e.text)));
    }

    /**
     * The widget's values from the store — single load point, also used to reload the widget
     * after the GitHub login flow (the flow writes provider + key directly to the store).
     */
    private ModelConfigWidget.ConnectionValues storeValues() {
        var store = getPreferenceStore();
        var devRecord = LlmPreferenceInitializer.buildWithDefaults().modelConfigFor(AgentModelConfig.DEV);
        return new ModelConfigWidget.ConnectionValues(providerOrNull(store.getString(PeonConstants.PREF_PROVIDER_TYPE)),
                store.getString(PeonConstants.PREF_URL), store.getString(PeonConstants.PREF_API_KEY), devRecord.think(),
                store.getString(PeonConstants.PREF_MODEL), devRecord.temperature(), devRecord.extraBody());
    }

    private static AiProvider providerOrNull(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        try {
            return AiProvider.valueOf(name);
        } catch (IllegalArgumentException e) {
            return null; // unknown stored value → the widget falls back to the first entry
        }
    }

    @Override
    public boolean performOk() {
        if (!super.performOk()) {
            return false;
        }
        // R-ATC-9: a bare '!' in the tools field rejects the WHOLE save — the store stays untouched.
        var toolsError = toolsValidationError();
        if (toolsError != null) {
            showToolsError(toolsError);
            return false;
        }
        var values = modelConfigWidget.getValues();
        var store = new EclipseLlmConfigStore(InstanceScope.INSTANCE.getNode(PeonConstants.PLUGIN_ID));
        // Single owner (R-DEF-9, ADR-0063): the basic page is the only editor of the base keys
        // and the dev default slot — the widget writes the base keys, an empty url/key removes
        // the key (empty = unset, never a null put: JFace's setValue(name, null) NPEs and leaves
        // a partial save).
        store.put(PeonConstants.PREF_PROVIDER_TYPE, values.provider().name());
        EclipseLlmConfigStore.putOrRemove(store, PeonConstants.PREF_URL, values.url());
        EclipseLlmConfigStore.putOrRemove(store, PeonConstants.PREF_API_KEY, values.apiKey());
        // The dev record is the base model: the saver writes llm.model + llm.agent.dev.think/extraBody/
        // temperature from the widget's values (hidden ≠ delete: a gated-off field returns its last
        // visible value, R-DEF-11) and removes the legacy llm.agent.dev.url/apiKey overrides — dev is
        // the default slot, it has no override keys (ADR-0062 clean break).
        LlmConfigSaver.saveAgentModelConfig(store, AgentModelConfig.DEV,
                LlmPreferenceInitializer.buildWithDefaults().modelConfigFor(AgentModelConfig.DEV).withModel(values.model())
                        .withThink(values.think()).withExtraBody(values.extraBody()).withTemperature(values.temperature()));
        // Raw CSV verbatim (R-ATC-7): blank removes the key (clean break: key gone = all tools).
        LlmConfigSaver.saveAgentTools(store, AgentModelConfig.DEV, StringUtil.stripToNull(toolsText.getText()));
        return true;
    }

    /** R-ATC-9: null when the typed tools value is valid, otherwise the error message. */
    private String toolsValidationError() {
        var tools = StringUtil.stripToNull(toolsText.getText());
        return ToolPolicy.hasEmptyNegation(ToolPolicy.parseAllowlist(tools))
                ? "The Tools field contains a bare '!'. A '!' must be followed by a tool name or prefix (e.g. !debugJava*)."
                : null;
    }

    /** The R-ATC-9 validation failure dialog — the seam tests record instead of opening a modal. */
    protected void showToolsError(String message) {
        MessageDialog.openError(getShell(), "Invalid Tools value", message);
    }

    /**
     * The preview button (R-ATC-8) for the dev tools field: shows the tools that would be
     * active for the <b>typed</b> CSV. Enabled only while a live {@link PeonAiService} exists
     * and a dev agent is resolvable.
     */
    private void addToolsPreviewButton(Composite grid) {
        var button = new Button(grid, SWT.PUSH);
        button.setText("Preview active tools…");
        button.setToolTipText("Shows the tools that would be active for the typed value");
        button.setLayoutData(new GridData(SWT.LEFT, SWT.CENTER, false, false));
        var service = ChatTabs.activeServiceOrNull(AiConfigPreferenceView.class);
        button.setEnabled(service != null && service.agentForPreviewSlot(AgentModelConfig.DEV) != null);
        button.addListener(SWT.Selection, e -> {
            var live = ChatTabs.activeServiceOrNull(AiConfigPreferenceView.class);
            if (live == null) {
                return;
            }
            var names = live.previewToolsFor(AgentModelConfig.DEV, StringUtil.stripToNull(toolsText.getText()));
            if (names != null) {
                ToolPreviewDialog.open(getShell(), "Active tools (dev)", names);
            }
        });
    }

    private void buildGithubLogin() {
        // GitHub Copilot login button (spans both grid columns like the help link
        // below)
        Button btnLogin = new Button(getFieldEditorParent(), SWT.PUSH);
        btnLogin.setText("Login with GitHub Copilot...");
        btnLogin.setToolTipText("Opens the GitHub Device Flow to obtain an OAuth token for Copilot");
        GridData btnGd = new GridData(SWT.LEFT, SWT.CENTER, false, false);
        btnGd.horizontalSpan = 2;
        btnLogin.setLayoutData(btnGd);
        btnLogin.addListener(SWT.Selection, e -> {
            new CopilotDeviceFlowDialog(getShell()).open();
            // Reload the widget so the page shows the saved token + provider,
            // preventing stale values from overwriting on OK/Apply.
            modelConfigWidget.load(storeValues());
        });
    }

    @Override
    public void init(IWorkbench workbench) {
    }
}
