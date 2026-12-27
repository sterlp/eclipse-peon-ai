package org.sterl.llmpeon.parts.config.widgets;

import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Text;

import java.util.function.Supplier;

import org.sterl.llmpeon.ai.AgentModelConfig;
import org.sterl.llmpeon.parts.ai.PeonAiService;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.provider.LlmProviders;
import org.sterl.llmpeon.provider.ThinkSupport;
import org.sterl.llmpeon.provider.ThinkValueSupport;
import org.sterl.llmpeon.shared.StringUtil;
import org.sterl.llmpeon.tool.ToolPolicy;

/**
 * One per-agent model-config section (url / api-key / model / think / temperature / extra-body JSON) on the
 * advanced config page. The think widget form and the extra-body visibility are driven by the
 * <b>base</b> provider's {@link org.sterl.llmpeon.provider.LlmProvider} (provider.md R5/R3) — the
 * provider itself stays base-level.
 *
 * <p>The model dropdown + refresh lives in the shared {@link ModelComboWidget}: fetched once
 * when the page opens (or on the refresh button), never while typing; a failed or empty list
 * falls back to the configured model only. SWT is encapsulated here; the value mappings live in
 * the SWT-free {@link ThinkValueSupport} (unit-testable without a Display).</p>
 *
 * <p>The base config is supplied <b>live</b> ({@code Supplier<LlmConfig>}) so the effective
 * connection identity is read at <b>fetch time</b> (model-loading.md R-ML1) — a base-URL edit
 * takes effect on the next fetch without reopening the page. The think widget form / extra-body
 * visibility are still determined from {@code base.get()} at construction (provider-level, not
 * per-fetch).</p>
 *
 * <p>The tools field (R-ATC-4) carries the slot's raw CSV tool allowlist
 * ({@code llm.agent.<id>.tools}) — present only for slots whose agent can actually call tools
 * (compact is excluded: {@code CompactService} builds its request without tools). Validation
 * (R-ATC-9) reuses {@link ToolPolicy} — one mechanism, no second detector.</p>
 */
public class AgentModelConfigSection extends Composite {

    private final String agentId;
    private final Supplier<LlmConfig> base;
    /** The service the preview resolves against — the active chat tab's, injected (GR-4: no static handle). */
    private final Supplier<PeonAiService> serviceSupplier;
    private final ThinkSupport thinkForm;
    private final Text urlText;
    private final Text keyText;
    private final ModelComboWidget modelWidget;
    private final Text temperatureText;
    private final boolean extraBodySupported;
    private final ExtraBodyWidget extraBody;
    private final Text toolsText; // null when the section has no tools field (compact)

    // exactly one of these is non-null, per thinkForm
    private Combo thinkCombo;
    private Text thinkText;

    public AgentModelConfigSection(Composite parent, String agentId, Supplier<LlmConfig> base,
            Supplier<PeonAiService> serviceSupplier, boolean toolsField) {
        super(parent, SWT.NONE);
        this.agentId = agentId;
        this.base = base;
        this.serviceSupplier = serviceSupplier;
        var provider = LlmProviders.of(base.get().getProviderType());
        this.thinkForm = provider.thinkSupport();
        this.extraBodySupported = provider.supportsExtraBody();
        setLayoutData(new GridData(SWT.FILL, SWT.BEGINNING, true, false));
        var sectionLayout = new GridLayout(2, false);
        sectionLayout.marginBottom = 0;
        setLayout(sectionLayout);
        this.urlText = addLabeledText("URL (empty = inherit base):");
        this.keyText = addLabeledText("API Key (empty = inherit base):");
        addLabel("Model:"); // ModelComboWidget contract: label before the widget
        this.modelWidget = new ModelComboWidget(this, agentId, this::prepareFetch);
        buildThink();
        this.temperatureText = addLabeledText("Temperature (empty = unset):");
        this.extraBody = new ExtraBodyWidget(this, extraBodySupported);
        this.toolsText = toolsField ? addLabeledText("Tools (CSV, empty = all):") : null;
        if (toolsField) {
            addPreviewButton();
        }
    }

    public String getAgentId() {
        return agentId;
    }

    /** Populates the widgets from the given record (null fields show as empty). */
    public void load(AgentModelConfig record) {
        urlText.setText(StringUtil.stripToEmpty(record.url()));
        keyText.setText(StringUtil.stripToEmpty(record.apiKey()));
        modelWidget.setModel(record.model());
        loadThink(record.think());
        temperatureText.setText(StringUtil.stripToEmpty(record.temperature()));
        extraBody.setBody(record.extraBody());
    }

    /** Reads the widgets back into a record (empty fields become null). */
    public AgentModelConfig getRecord() {
        return new AgentModelConfig(
                StringUtil.stripToNull(urlText.getText()),
                StringUtil.stripToNull(keyText.getText()),
                StringUtil.stripToNull(modelWidget.getModel()),
                readThink(),
                extraBodySupported ? extraBody.getExtraBody() : null, // construction gate (R-MCW-5): hidden → null, no R-DEF-11
                StringUtil.stripToNull(temperatureText.getText()));
    }

    /** Populates the tools field from the stored raw CSV (null-safe; no-op without a field). */
    public void loadTools(String csv) {
        if (toolsText != null) {
            toolsText.setText(StringUtil.stripToEmpty(csv));
        }
    }

    /** The typed raw CSV (null when empty or the section has no tools field). */
    public String getTools() {
        return toolsText == null ? null : StringUtil.stripToNull(toolsText.getText());
    }

    /** R-ATC-9: the typed value must not contain a bare {@code !} (empty negation). */
    public boolean isToolsValid() {
        return !ToolPolicy.hasEmptyNegation(ToolPolicy.parseAllowlist(getTools()));
    }

    /**
     * The preview button (R-ATC-8): shows the tools that would be active for the <b>typed</b>
     * CSV. Enabled only while a live {@link PeonAiService} exists (the agent/ToolService backing
     * the resolution); the search slot is the exception (Q2) — it resolves via
     * {@code SearchAgentTool}, no AiAgent needed.
     */
    private void addPreviewButton() {
        var button = new Button(this, SWT.PUSH);
        button.setText("Preview active tools…");
        button.setToolTipText("Shows the tools that would be active for the typed value");
        button.setLayoutData(new GridData(SWT.LEFT, SWT.CENTER, false, false));
        button.setEnabled(previewAvailable());
        button.addListener(SWT.Selection, e -> showPreview());
    }

    private boolean previewAvailable() {
        var service = serviceSupplier.get();
        if (service == null) {
            return false;
        }
        if (AgentModelConfig.SEARCH.equals(agentId)) {
            return true; // Q2: no AiAgent — resolved via SearchAgentTool
        }
        return service.agentForPreviewSlot(agentId) != null;
    }

    private void showPreview() {
        var service = serviceSupplier.get();
        if (service == null) {
            return;
        }
        var names = service.previewToolsFor(agentId, StringUtil.stripToNull(toolsText.getText()));
        if (names != null) {
            ToolPreviewDialog.open(getShell(), "Active tools (" + agentId + ")", names);
        }
    }

    /** Fetches the model list for the current widget values (page open). Cached per identity. */
    public void fetchModels() {
        modelWidget.fetchModels();
    }

    /**
     * UI-thread snapshot of the effective connection for the current widget values, captured
     * before the background fetch Job starts. The Job body reads only this snapshot — never the
     * widgets (SWT widgets are not thread-safe; reading them off the UI thread throws
     * {@code SWTException: Invalid thread access}).
     */
    private ModelComboWidget.FetchSnapshot prepareFetch() {
        var effective = base.get().effectiveConnectionFor(getRecord());
        return new ModelComboWidget.FetchSnapshot(effective.identity(), effective.buildConfig());
    }

    // --- widget construction ---

    private void buildThink() {
        if (thinkForm instanceof ThinkSupport.Toggle) {
            addLabel("Think:");
            thinkCombo = new Combo(this, SWT.BORDER);
            thinkCombo.setItems(ThinkValueSupport.toggleItems().toArray(String[]::new));
            thinkCombo.setText("");
            thinkCombo.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        } else if (thinkForm instanceof ThinkSupport.Values v) {
            addLabel("Think:");
            thinkCombo = new Combo(this, SWT.BORDER);
            thinkCombo.setItems(v.values().toArray(String[]::new)); // real values, no off/auto (ADR-0064); empty → nothing selected
            thinkCombo.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        } else if (thinkForm instanceof ThinkSupport.FreeString || thinkForm instanceof ThinkSupport.Unknown) {
            addLabel("Think (empty = unset):");
            thinkText = new Text(this, SWT.BORDER);
            thinkText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        }
        // ThinkSupport.None → no per-request think input, widget hidden
    }

    private Text addLabeledText(String label) {
        addLabel(label);
        var text = new Text(this, SWT.BORDER);
        text.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        return text;
    }

    private void addLabel(String text) {
        var label = new Label(this, SWT.NONE);
        label.setText(text);
        label.setLayoutData(new GridData(SWT.END, SWT.CENTER, false, false));
    }

    // --- think value handling (values verbatim, ADR-0064; toggle items via the SWT-free helper) ---

    private void loadThink(String stored) {
        if (thinkForm instanceof ThinkSupport.Toggle) {
            thinkCombo.setText(StringUtil.stripToEmpty(stored));
        } else if (thinkForm instanceof ThinkSupport.Values) {
            var v = StringUtil.stripToEmpty(stored);
            int idx = thinkCombo.indexOf(v);
            if (idx >= 0) thinkCombo.select(idx);
            else thinkCombo.setText(v); // verbatim, no whitelist (ADR-0064); empty → nothing selected
        } else if (thinkForm instanceof ThinkSupport.FreeString || thinkForm instanceof ThinkSupport.Unknown) {
            thinkText.setText(StringUtil.stripToEmpty(stored));
        }
        // ThinkSupport.None → hidden
    }

    private String readThink() {
        if (thinkForm instanceof ThinkSupport.Toggle) {
            return StringUtil.stripToEmpty(thinkCombo.getText());
        } else if (thinkForm instanceof ThinkSupport.Values) {
            return StringUtil.stripToEmpty(thinkCombo.getText());
        } else if (thinkForm instanceof ThinkSupport.FreeString || thinkForm instanceof ThinkSupport.Unknown) {
            return StringUtil.stripToEmpty(thinkText.getText());
        }
        return ""; // ThinkSupport.None
    }
}
