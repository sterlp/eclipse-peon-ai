package org.sterl.llmpeon.parts.config.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.sterl.llmpeon.ai.AgentModelConfig;
import org.sterl.llmpeon.ai.ConnectionIdentity;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.ai.ModelListCache;
import org.sterl.llmpeon.ai.model.AiModel;
import org.sterl.llmpeon.parts.shared.EclipseUtil;
import org.sterl.llmpeon.provider.LlmProviders;
import org.sterl.llmpeon.shared.StringUtil;

/**
 * Model dropdown (editable combo) + refresh button. Owns the model-list lifecycle: fetch Job,
 * cache per {@link ConnectionIdentity}, stale-guard, apply (see {@code docs/model-loading.md}
 * R-ML4). Two construction modes: grid (config pages) and caller-owned combo/button (chat).
 *
 * <p>Contract for the grid constructor: the caller must place the "Model:" label in the parent grid
 * before calling this constructor.</p>
 */
public class ModelComboWidget {

    private final String jobName;
    private final Supplier<FetchSnapshot> snapshotProvider;
    private final Combo modelCombo;

    /**
     * Builds combo + refresh button into a 2-column grid (config pages).
     *
     * @param parent           the 2-column grid to build into (basic page or agent section);
     *                         the caller's "Model:" label must already occupy its label cell
     * @param jobName          used in the background Job names (e.g. the agent id or "base")
     * @param snapshotProvider UI-thread supplier of the effective connection for the current
     *                         settings — read when a fetch starts and for the stale-guard
     */
    public ModelComboWidget(Composite parent, String jobName, Supplier<FetchSnapshot> snapshotProvider) {
        this(newGridCombo(parent), newGridRefresh(parent), jobName, snapshotProvider);
    }

    /**
     * Attaches the load/apply lifecycle to a combo and refresh button the caller already created
     * (caller owns layout, label and texts).
     *
     * @param combo            the editable model combo
     * @param refresh          the refresh button — its selection triggers a manual refetch
     * @param jobName          used in the background Job names
     * @param snapshotProvider UI-thread supplier of the effective connection for the current
     *                         settings — read when a fetch starts and for the stale-guard
     */
    public ModelComboWidget(Combo combo, Button refresh, String jobName, Supplier<FetchSnapshot> snapshotProvider) {
        this.jobName = jobName;
        this.snapshotProvider = snapshotProvider;
        this.modelCombo = combo;
        refresh.addListener(SWT.Selection, e -> refreshModels());
    }

    private static Combo newGridCombo(Composite parent) {
        var combo = new Combo(parent, SWT.BORDER);
        combo.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        return combo;
    }

    private static Button newGridRefresh(Composite parent) {
        var refresh = new Button(parent, SWT.PUSH);
        refresh.setText("Refresh");
        refresh.setToolTipText("Reload the model list for this connection");
        var refreshGd = new GridData(SWT.LEFT, SWT.CENTER, false, false);
        refreshGd.horizontalSpan = 2;
        refresh.setLayoutData(refreshGd);
        return refresh;
    }

    /** Sets the configured model (null shows as empty). */
    public void setModel(String model) {
        modelCombo.setText(StringUtil.stripToEmpty(model));
    }

    /** The currently shown model (may be the user's free text). */
    public String getModel() {
        return modelCombo.getText();
    }

    // --- model list (per ConnectionIdentity, cached on success only) ---

    public void fetchModels() {
        var snapshot = snapshotProvider.get(); // UI thread: capture before the background Job
        var known = ModelListCache.instance().cached(snapshot.identity());
        if (known != null) {
            applyModelList(known, snapshot.identity());
            return;
        }
        Job.create("Loading models (" + jobName + ")", monitor -> {
            var list = ModelListCache.instance().getOrFetch(snapshot.identity(), fetchList(snapshot));
            applyModelList(list, snapshot.identity());
            return Status.OK_STATUS;
        }).schedule();
    }

    /** Manual refresh: always refetches; a failed fetch keeps the previous list. */
    private void refreshModels() {
        var snapshot = snapshotProvider.get(); // UI thread: capture before the background Job
        Job.create("Refreshing models (" + jobName + ")", monitor -> {
            var cache = ModelListCache.instance();
            var list = cache.refresh(snapshot.identity(), fetchList(snapshot));
            applyModelList(list != null ? list : cache.cached(snapshot.identity()), snapshot.identity());
            return Status.OK_STATUS;
        }).schedule();
    }

    /**
     * UI-thread snapshot of the effective connection for the current settings, captured before
     * the background fetch Job starts. The Job body reads only this snapshot — never the
     * widgets (SWT widgets are not thread-safe; reading them off the UI thread throws
     * {@code SWTException: Invalid thread access}).
     */
    public record FetchSnapshot(ConnectionIdentity identity, LlmConfig buildConfig) {}

    /** SWT-free: the fetcher for a captured snapshot — safe to run in a background Job. */
    public static Supplier<List<AiModel>> fetchList(FetchSnapshot snapshot) {
        return () -> LlmProviders.of(snapshot.identity().provider()).listAiModels(snapshot.buildConfig());
    }

    /** SWT-free base snapshot for the basic page (no per-agent overrides). */
    public static FetchSnapshot baseSnapshot(LlmConfig base) {
        return snapshotFor(base, AgentModelConfig.empty());
    }

    public static FetchSnapshot snapshotFor(LlmConfig base, AgentModelConfig record) {
        var effective = base.effectiveConnectionFor(record);
        return new FetchSnapshot(effective.identity(), effective.buildConfig());
    }

    /**
     * Applies the fetched model list to the combo. No-append rule (R-ML4): the list holds the
     * server's entries only — the typed field text is never added as an entry. If the field text
     * matches an entry case-insensitively, the server's ID wins (canonical) and is selected;
     * otherwise the field text stays verbatim.
     */
    private void applyModelList(List<AiModel> fetched, ConnectionIdentity identity) {
        EclipseUtil.runInUiThread(modelCombo, () -> {
            if (!identity.equals(snapshotProvider.get().identity())) return; // settings changed while fetching — stale
            var items = new ArrayList<String>();
            if (fetched != null) items.addAll(fetched.stream().map(AiModel::getId).toList());
            var configured = StringUtil.stripToNull(modelCombo.getText());
            var idx = indexOfIgnoreCase(items, configured);
            modelCombo.setItems(items.toArray(String[]::new));
            // macOS SWT: setItems clears the text and select() alone does not restore it (measured
            // 2026-12-13: idx=27 yet text='' — the chat combo showed empty after every list apply).
            // setText with the canonical server ID does; the typed-text branch below already relied on it.
            if (idx >= 0) {
                modelCombo.select(idx);
                modelCombo.setText(items.get(idx));
            } else if (configured != null) modelCombo.setText(configured);
        });
    }

    /** First position whose entry equals value case-insensitively; -1 for null value or no match. */
    private static int indexOfIgnoreCase(List<String> items, String value) {
        if (value == null) return -1;
        for (var i = 0; i < items.size(); i++) {
            if (value.equalsIgnoreCase(items.get(i))) return i;
        }
        return -1;
    }
}
