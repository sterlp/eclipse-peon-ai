package org.sterl.llmpeon.test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Group;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Text;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.osgi.service.prefs.BackingStoreException;
import org.sterl.llmpeon.ai.AgentModelConfig;
import org.sterl.llmpeon.ai.LlmConfigKeys;
import org.sterl.llmpeon.ai.ModelListCache;
import org.sterl.llmpeon.parts.PeonConstants;
import org.sterl.llmpeon.parts.config.AiConfigPreferenceView;
import org.sterl.llmpeon.parts.config.EclipseLlmConfigStore;

/**
 * Page-level test for the basic config page after the {@link ModelConfigWidget} rewiring
 * (ADR-0060) and the "Default for all agents" group (ADR-0063): the connection fields live in
 * the group's widget in the binding order, OK persists the widget values (incl. the dev
 * think/extra-body slot), and Reload/Ping never touch the store.
 *
 * <p>The group's grid is addressed by its field captions ({@link SwtUi#controlAfter},
 * {@link SwtUi#renderedLabelTexts}) — never by a child index or a child count: the caption is what
 * the user sees, so a field added, removed or moved in the grid is reported by name. The field
 * lists name what the page shows; provider-gated controls are never disposed (they stay in
 * {@code getChildren()} with {@code GridData.exclude=true}), which is why every list is tied to
 * the provider the fixture stores.</p>
 *
 * <p>No-cross-run-state rule: the fixture is written VOR the page build (the page reads the
 * store at build time) and the original values of the tracked keys are restored in finally. Store
 * reads go through {@link org.osgi.service.prefs.Preferences} — the truth below the
 * ScopedPreferenceStore cache.</p>
 */
public class AiConfigPreferenceViewTest extends AbstractSwtUiTest {

    private static final long WAIT_TIMEOUT_MS = 5_000;
    private static final String THINK_KEY = LlmConfigKeys.agentKey(AgentModelConfig.DEV, LlmConfigKeys.AGENT_FIELD_THINK);
    private static final String TEMPERATURE_KEY = LlmConfigKeys.agentKey(AgentModelConfig.DEV,
            LlmConfigKeys.AGENT_FIELD_TEMPERATURE);
    private static final String EXTRA_BODY_KEY = LlmConfigKeys.agentKey(AgentModelConfig.DEV,
            LlmConfigKeys.AGENT_FIELD_EXTRA_BODY);
    private static final String DEV_TOOLS_KEY = LlmConfigKeys.agentKey(AgentModelConfig.DEV,
            LlmConfigKeys.AGENT_FIELD_TOOLS);

    // the group grid's field captions in binding order — the page's own wording, not a test label
    private static final String PROVIDER_LABEL = "Provider Type:";
    private static final String URL_LABEL = "URL (incl. port):";
    private static final String API_KEY_LABEL = "API Key:";
    private static final String MODEL_LABEL = "Model:";
    private static final String THINK_LABEL = "Think (Default):";
    private static final String TEMPERATURE_LABEL = "Temperature (empty = unset):";
    private static final String EXTRA_BODY_LABEL = "Extra body (JSON):";
    private static final String TOOLS_LABEL = "Tools (CSV, empty = all):";

    /** The rendered grid for the Ollama fixture — extra body and its cache hint are provider-gated off. */
    private static final List<String> FIELDS_OLLAMA = List.of(PROVIDER_LABEL, URL_LABEL, API_KEY_LABEL, MODEL_LABEL,
            THINK_LABEL, TEMPERATURE_LABEL, TOOLS_LABEL);

    /** The rendered grid once the provider carries extra body: field, examples row and hint join it. */
    private static final List<String> FIELDS_EXTRA_BODY = List.of(PROVIDER_LABEL, URL_LABEL, API_KEY_LABEL,
            MODEL_LABEL, THINK_LABEL, TEMPERATURE_LABEL, EXTRA_BODY_LABEL, SwtUi.EXTRA_BODY_CACHE_HINT, TOOLS_LABEL);

    private static final List<String> KEYS = List.of(PeonConstants.PREF_PROVIDER_TYPE, PeonConstants.PREF_URL,
            PeonConstants.PREF_API_KEY, PeonConstants.PREF_MODEL, THINK_KEY, TEMPERATURE_KEY, EXTRA_BODY_KEY,
            DEV_TOOLS_KEY);

    private IEclipsePreferences prefs;
    private Map<String, String> original;

    @Before
    public void setUpStore() {
        ModelListCache.instance().clear();
        prefs = InstanceScope.INSTANCE.getNode(PeonConstants.PLUGIN_ID);
        original = new HashMap<>();
        for (var key : KEYS) {
            original.put(key, prefs.get(key, null));
        }
        // Fixture VOR the page build: Ollama · dead URL · empty key · fixture model · unset
        // think/temperature/extraBody
        var store = new EclipseLlmConfigStore(prefs);
        store.put(PeonConstants.PREF_PROVIDER_TYPE, "OLLAMA");
        store.put(PeonConstants.PREF_URL, "http://127.0.0.1:1");
        store.put(PeonConstants.PREF_API_KEY, "");
        store.put(PeonConstants.PREF_MODEL, "fixture-model");
        store.remove(THINK_KEY);
        store.remove(TEMPERATURE_KEY);
        store.remove(EXTRA_BODY_KEY);
    }

    @After
    public void restoreStore() {
        ModelListCache.instance().clear();
        if (original == null) {
            return;
        }
        for (var entry : original.entrySet()) {
            if (entry.getValue() == null) {
                prefs.remove(entry.getKey());
            } else {
                prefs.put(entry.getKey(), entry.getValue());
            }
        }
        try {
            prefs.flush();
        } catch (BackingStoreException e) {
            throw new AssertionError("store restore flush failed", e);
        }
    }

    // UC-MCW-6
    @Test
    public void performOkPersistsWidgetValues() {
        // GIVEN the basic page is built (fixture: Ollama · dead URL · empty key · fixture-model · unset think)
        var page = ui(() -> buildPage());
        var parent = ui(() -> fieldEditorParent(page));

        // THEN the connection fields sit in the "Default for all agents" group in the binding order
        // — the named list is the whole claim: every field once, in this order, nothing extra
        // (a loose connection field editor in this grid would add a caption here)
        assertEquals(FIELDS_OLLAMA, ui(() -> SwtUi.renderedLabelTexts(parent)));
        ui(() -> {
            var provider = providerCombo(parent);
            assertTrue("provider combo must be read-only", (provider.getStyle() & SWT.READ_ONLY) != 0);
            assertEquals(9, provider.getItemCount());
            assertEquals("Ping", controlAfter(parent, URL_LABEL, Button.class).getText());
            assertEquals("fixture-model", modelCombo(parent).getText());
            assertEquals("Refresh", controlAfter(parent, MODEL_LABEL, Button.class).getText());
            assertArrayEquals(new String[] { "", "true", "false" }, thinkCombo(parent).getItems());
            return null;
        });

        // WHEN the widget values change (provider → OpenAI, url/key/model typed, think selected) and OK is pressed
        ui(() -> {
            selectProvider(parent, "OpenAI (llama.cpp, unsloth, OmniRoute)");
            urlText(parent).setText("http://127.0.0.1:9/v1");
            apiKeyText(parent).setText("sk-test-123");
            modelCombo(parent).setText("gpt-4o");
            var think = thinkCombo(parent);
            think.select(think.indexOf("low"));
            return null;
        });

        // AND the binding field order survives the provider switch — think stays between model and
        // temperature instead of moving to the page end — and the extra body appears live for the
        // supporting provider
        assertEquals(FIELDS_EXTRA_BODY, ui(() -> SwtUi.renderedLabelTexts(parent)));

        ui(page::performOk);

        // THEN the store carries provider/url/key/model + the dev think
        assertEquals("OPEN_AI", prefs.get(PeonConstants.PREF_PROVIDER_TYPE, null));
        assertEquals("http://127.0.0.1:9/v1", prefs.get(PeonConstants.PREF_URL, null));
        assertEquals("sk-test-123", prefs.get(PeonConstants.PREF_API_KEY, null));
        assertEquals("gpt-4o", prefs.get(PeonConstants.PREF_MODEL, null));
        assertEquals("low", prefs.get(THINK_KEY, null));
    }

    // UC-DEF-8
    @Test
    public void performOkPersistsTemperature() {
        // GIVEN the basic page is built (fixture: unset temperature → empty field)
        var page = ui(() -> buildPage());
        var parent = ui(() -> fieldEditorParent(page));
        assertEquals("unset temperature loads as an empty field", "", temperatureText(parent).getText());

        // WHEN the temperature is typed and OK is pressed — the key field must be non-empty:
        // performOk's setValue(null) NPEs in the JFace store for an empty key (preexisting bug,
        // reported to the PO — not fixed in this increment)
        ui(() -> {
            temperatureText(parent).setText("0.7");
            apiKeyText(parent).setText("sk-test-123");
            return null;
        });
        ui(page::performOk);

        // THEN the dev temperature key carries the value
        assertEquals("0.7", prefs.get(TEMPERATURE_KEY, null));
    }

    @Test
    public void performOkWithEmptyUrlAndApiKey_removesKeysAndSavesCompletely() {
        // GIVEN the basic page is built (fixture: Ollama · dead URL · empty key · fixture-model · unset think/temperature)
        var page = ui(() -> buildPage());
        var parent = ui(() -> fieldEditorParent(page));

        // WHEN URL and API key are cleared, think/temperature are set and OK is pressed —
        // empty = unset: both keys must be removed (not null-put — JFace's setValue(name, null)
        // NPEd on the empty key and left a partial save), and the save must run to completion
        ui(() -> {
            urlText(parent).setText("");
            apiKeyText(parent).setText("");
            var think = thinkCombo(parent);
            think.select(think.indexOf("true"));
            temperatureText(parent).setText("0.7");
            return null;
        });
        ui(page::performOk);

        // THEN both empty keys are removed (not stored as empty strings) and the rest of the save completed
        assertNull("empty URL must remove the key, not store an empty value", prefs.get(PeonConstants.PREF_URL, null));
        assertNull("empty API key must remove the key, not store an empty value", prefs.get(PeonConstants.PREF_API_KEY, null));
        assertEquals("OLLAMA", prefs.get(PeonConstants.PREF_PROVIDER_TYPE, null));
        assertEquals("fixture-model", prefs.get(PeonConstants.PREF_MODEL, null));
        assertEquals("true", prefs.get(THINK_KEY, null));
        assertEquals("0.7", prefs.get(TEMPERATURE_KEY, null));
    }

    // UC-DEF-11
    @Test
    public void hiddenThinkKeySurvivesOk() {
        // GIVEN the fixture is Gemini (no think support → the think field is hidden) with a stored dev think
        var store = new EclipseLlmConfigStore(prefs);
        store.put(PeonConstants.PREF_PROVIDER_TYPE, "GOOGLE_GEMINI");
        store.put(THINK_KEY, "false");

        // WHEN the page is built and OK is pressed without any change
        var page = ui(() -> buildPage());
        ui(page::performOk);

        // THEN the stored think key survives (hidden ≠ delete: the hidden field returns its last visible value)
        assertEquals("false", prefs.get(THINK_KEY, null));
    }

    // UC-DEF-9
    @Test
    public void showsDefaultForAllAgentsGroup() {
        // GIVEN the fixture is OpenAI (extra-body capable) and the basic page is built
        var store = new EclipseLlmConfigStore(prefs);
        store.put(PeonConstants.PREF_PROVIDER_TYPE, "OPEN_AI");
        var page = ui(() -> buildPage());
        var parent = ui(() -> fieldEditorParent(page));

        // THEN the widget builds into the group's grid, and that grid shows the full dev slot as
        // named fields in binding order — extra body visible for the supporting provider, its
        // cache hint a grid Label like every other caption
        var group = (Group) ui(() -> findControl(page.getControl(),
                c -> c instanceof Group g && "Default for all agents".equals(g.getText())));
        assertNotNull("Default for all agents group not found", group);
        assertEquals("the widget builds into the group's grid", parent, group.getChildren()[0]);
        assertEquals(FIELDS_EXTRA_BODY, ui(() -> SwtUi.renderedLabelTexts(parent)));
    }

    // UC-ATC-1
    @Test
    public void performOkPersistsDevTools() {
        // GIVEN the basic page is built (fixture: no stored dev tools → empty field)
        var page = ui(() -> buildPage());
        var parent = ui(() -> fieldEditorParent(page));
        assertEquals("unset tools load as an empty field", "", toolsText(parent).getText());

        // WHEN the dev tools CSV is typed and OK is pressed
        ui(() -> {
            toolsText(parent).setText("eclipse, !debugJava*");
            return null;
        });
        ui(page::performOk);

        // THEN the dev tools key carries the raw CSV verbatim (R-ATC-7: raw string, no parse at save)
        assertEquals("eclipse, !debugJava*", prefs.get(DEV_TOOLS_KEY, null));
    }

    // UC-ATC-3
    @Test
    public void performOkRemovesDevToolsWhenEmpty() {
        // GIVEN the fixture stores a dev tools value
        var store = new EclipseLlmConfigStore(prefs);
        store.put(DEV_TOOLS_KEY, "eclipse");
        var page = ui(() -> buildPage());
        var parent = ui(() -> fieldEditorParent(page));
        assertEquals("eclipse", toolsText(parent).getText());

        // WHEN the field is cleared and OK is pressed
        ui(() -> {
            toolsText(parent).setText("");
            return null;
        });
        ui(page::performOk);

        // THEN the key is removed (absent = all tools, R-ATC-3 clean break)
        assertNull("cleared tools must remove the key", prefs.get(DEV_TOOLS_KEY, null));
    }

    // R-ATC-9
    @Test
    public void performOkRejectsBareBangKeepsStore() {
        // GIVEN the fixture stores a dev tools value and the page records the validation error
        var store = new EclipseLlmConfigStore(prefs);
        store.put(DEV_TOOLS_KEY, "eclipse");
        final String[] error = new String[1];
        var page = ui(() -> buildPage(new AiConfigPreferenceView() {
            @Override
            protected void showToolsError(String message) {
                error[0] = message;
            }
        }));
        var parent = ui(() -> fieldEditorParent(page));
        ui(() -> {
            toolsText(parent).setText("eclipse, !");
            return null;
        });

        // WHEN OK is pressed with a bare '!' in the tools field
        var ok = ui(page::performOk);

        // THEN the save is refused (error reported) and the store is UNCHANGED
        assertFalse("performOk must refuse a bare '!'", ok);
        assertNotNull("the error must be reported", error[0]);
        assertTrue("the error must name the bare '!', was: " + error[0], error[0].contains("bare '!'"));
        assertEquals("eclipse", prefs.get(DEV_TOOLS_KEY, null));
    }

    // R-ATC-8: the dev tools field carries its preview button (declaration-level, no render test).
    @Test
    public void devToolsFieldCarriesPreviewButton() {
        // GIVEN the basic page is built
        var page = ui(() -> buildPage());
        var parent = ui(() -> fieldEditorParent(page));

        // THEN the dev tools field has a preview button next to it
        assertEquals("Preview active tools…", ui(() -> controlAfter(parent, TOOLS_LABEL, Button.class)).getText());
    }

    // UC-DEF-9
    @Test
    public void performOkPersistsExtraBody() {
        // GIVEN the fixture is OpenAI (extra-body capable) and the page is built
        var store = new EclipseLlmConfigStore(prefs);
        store.put(PeonConstants.PREF_PROVIDER_TYPE, "OPEN_AI");
        var page = ui(() -> buildPage());
        var parent = ui(() -> fieldEditorParent(page));

        // WHEN extra-body JSON is typed and OK is pressed
        ui(() -> {
            extraBodyText(parent).setText("{\"reasoning_effort\":\"high\"}");
            return null;
        });
        ui(page::performOk);

        // THEN the dev extra-body key carries the JSON
        assertEquals("{\"reasoning_effort\":\"high\"}", prefs.get(EXTRA_BODY_KEY, null));

        // AND clearing the field and pressing OK again removes the key (empty = unset)
        ui(() -> {
            extraBodyText(parent).setText("");
            return null;
        });
        ui(page::performOk);
        assertNull("cleared extra body must remove the key", prefs.get(EXTRA_BODY_KEY, null));
    }

    // UC-DEF-11
    @Test
    public void hiddenExtraBodyKeySurvivesOk() {
        // GIVEN the fixture is Ollama (no extra-body support → the field is hidden) with a stored dev extra body
        var store = new EclipseLlmConfigStore(prefs);
        store.put(EXTRA_BODY_KEY, "{\"a\":1}");

        // WHEN the page is built and OK is pressed without any change
        var page = ui(() -> buildPage());
        ui(page::performOk);

        // THEN the stored extra-body key survives (hidden ≠ delete: the hidden field returns its last visible value)
        assertEquals("{\"a\":1}", prefs.get(EXTRA_BODY_KEY, null));
    }

    // UC-MCW-4
    @Test
    public void reloadDoesNotTouchStore() {
        // GIVEN the widget's URL is changed to the mock server (new identity, no Apply)
        var page = ui(() -> buildPage());
        var parent = ui(() -> fieldEditorParent(page));
        ui(() -> {
            selectProvider(parent, "OpenAI (llama.cpp, unsloth, OmniRoute)");
            urlText(parent).setText(mockLlmServer.getUrl());
            return null;
        });

        // WHEN Reload delivers a list under the new widget identity
        ui(() -> {
            clickRefresh(parent);
            return null;
        });
        waitUntil(() -> ui(() -> modelItems(parent).length) > 0, "model list not applied");

        // THEN the connection keys still carry the stored values
        assertEquals("OLLAMA", prefs.get(PeonConstants.PREF_PROVIDER_TYPE, null));
        assertEquals("http://127.0.0.1:1", prefs.get(PeonConstants.PREF_URL, null));
        assertEquals("", prefs.get(PeonConstants.PREF_API_KEY, null));
        assertEquals("fixture-model", prefs.get(PeonConstants.PREF_MODEL, null));
        assertNull(prefs.get(THINK_KEY, null));
    }

    // UC-MCW-3
    @Test
    public void reloadDoesNotPersist() {
        // GIVEN the widget's URL is changed and Reload succeeded under the new identity
        var page = ui(() -> buildPage());
        var parent = ui(() -> fieldEditorParent(page));
        ui(() -> {
            selectProvider(parent, "OpenAI (llama.cpp, unsloth, OmniRoute)");
            urlText(parent).setText(mockLlmServer.getUrl());
            return null;
        });
        ui(() -> {
            clickRefresh(parent);
            return null;
        });
        waitUntil(() -> ui(() -> modelItems(parent).length) > 0, "model list not applied");

        // WHEN the page is cancelled
        ui(page::performCancel);

        // THEN the store is unchanged (old state)
        assertEquals("OLLAMA", prefs.get(PeonConstants.PREF_PROVIDER_TYPE, null));
        assertEquals("http://127.0.0.1:1", prefs.get(PeonConstants.PREF_URL, null));
        assertEquals("", prefs.get(PeonConstants.PREF_API_KEY, null));
        assertEquals("fixture-model", prefs.get(PeonConstants.PREF_MODEL, null));
        assertNull(prefs.get(THINK_KEY, null));
    }

    // --- helpers ---

    /** UI-thread only. Builds the page into the test shell (like a preference dialog would). */
    private AiConfigPreferenceView buildPage() {
        return buildPage(new AiConfigPreferenceView());
    }

    /** UI-thread only. Builds the given page into the test shell (seam subclasses record dialogs). */
    private AiConfigPreferenceView buildPage(AiConfigPreferenceView page) {
        page.createControl(shell);
        return page;
    }

    /** UI-thread only. The 2-column grid the field editors (and the widget) build into. */
    private static Composite fieldEditorParent(AiConfigPreferenceView page) {
        var providerLabel = findControl(page.getControl(),
                c -> c instanceof Label l && PROVIDER_LABEL.equals(l.getText()));
        assertNotNull("provider label not found under the page control", providerLabel);
        return providerLabel.getParent();
    }

    private static Control findControl(Control root, java.util.function.Predicate<Control> match) {
        if (match.test(root)) {
            return root;
        }
        if (root instanceof Composite composite) {
            for (var child : composite.getChildren()) {
                var found = findControl(child, match);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** UI-thread only. The real combo selection trigger: select + Selection event (like a user pick). */
    private static void selectProvider(Composite parent, String label) {
        var combo = providerCombo(parent);
        var idx = combo.indexOf(label);
        if (idx < 0) {
            throw new AssertionError("no provider entry labeled '" + label + "'");
        }
        combo.select(idx);
        combo.notifyListeners(SWT.Selection, null);
    }

    /** UI-thread only. The widget's Refresh button (the control after the model combo). */
    private static void clickRefresh(Composite parent) {
        controlAfter(parent, MODEL_LABEL, Button.class).notifyListeners(SWT.Selection, null);
    }

    // the group grid's fields, by caption — see the class Javadoc for why not by index

    private static Combo providerCombo(Composite parent) {
        return controlAfter(parent, PROVIDER_LABEL, Combo.class);
    }

    private static Text urlText(Composite parent) {
        return controlAfter(parent, URL_LABEL, Text.class);
    }

    private static Text apiKeyText(Composite parent) {
        return controlAfter(parent, API_KEY_LABEL, Text.class);
    }

    /** UI-thread only. The widget's model combo (slot 4 of the binding order). */
    private static Combo modelCombo(Composite parent) {
        return controlAfter(parent, MODEL_LABEL, Combo.class);
    }

    private static Combo thinkCombo(Composite parent) {
        return controlAfter(parent, THINK_LABEL, Combo.class);
    }

    /** UI-thread only. The widget's temperature field (binding 6 of the order). */
    private static Text temperatureText(Composite parent) {
        return controlAfter(parent, TEMPERATURE_LABEL, Text.class);
    }

    /** UI-thread only. The widget's extra-body field (binding 7 of the order). */
    private static Text extraBodyText(Composite parent) {
        return controlAfter(parent, EXTRA_BODY_LABEL, Text.class);
    }

    /** UI-thread only. The dev tools field (last binding of the group's grid, after the extra body). */
    private static Text toolsText(Composite parent) {
        return controlAfter(parent, TOOLS_LABEL, Text.class);
    }

    /** UI-thread only. */
    private static String[] modelItems(Composite parent) {
        return modelCombo(parent).getItems();
    }

    /** UI-thread only. The control belonging to the given field caption. */
    private static <T extends Control> T controlAfter(Composite parent, String labelText, Class<T> type) {
        return SwtUi.controlAfter(parent, labelText, type);
    }

    private void waitUntil(BooleanSupplier condition, String timeoutMessage) {
        long deadline = System.currentTimeMillis() + WAIT_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            if (Display.getCurrent() != null) {
                while (display.readAndDispatch()) {
                    // Drain UI updates posted by the background model-fetch job.
                }
            }
            sleep(50);
        }
        throw new AssertionError(timeoutMessage + " (after " + WAIT_TIMEOUT_MS + "ms)");
    }
}
