package org.sterl.llmpeon.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Group;
import org.eclipse.swt.widgets.Text;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.osgi.service.prefs.BackingStoreException;
import org.sterl.llmpeon.ai.AgentModelConfig;
import org.sterl.llmpeon.ai.LlmConfigKeys;
import org.sterl.llmpeon.ai.ModelListCache;
import org.sterl.llmpeon.parts.PeonConstants;
import org.sterl.llmpeon.parts.config.AiAdvancedPreferenceView;
import org.sterl.llmpeon.parts.config.EclipseLlmConfigStore;

/**
 * Page-level test for the advanced config page (ADR-0063, single owner): the page carries only
 * the per-agent override sections (po/plan/search/compact) — OK writes exactly the per-agent
 * slot keys, never the base keys or the dev default slot (owned by the basic page).
 *
 * <p>A section is addressed by its field captions ({@link SwtUi#controlAfter},
 * {@link SwtUi#labelTexts}) — never by a child index or a child count, so a field added, removed
 * or moved inside a section is reported by name. The lists are the OpenAI base fixture's view:
 * provider-gated controls (extra body, think) are created once and only toggled via
 * {@code GridData.exclude}, so they stay in {@code getChildren()} and are part of the list here —
 * unlike on the basic page, the section's gate is frozen at construction, not switched live.</p>
 *
 * <p>No-cross-run-state rule: the fixture is written VOR the page build (the page reads the
 * store at build time) and the original values are restored in finally.</p>
 */
public class AiAdvancedPreferenceViewTest extends AbstractSwtUiTest {

    private static final String DEV_THINK_KEY = LlmConfigKeys.agentKey(AgentModelConfig.DEV, LlmConfigKeys.AGENT_FIELD_THINK);
    private static final String DEV_TEMPERATURE_KEY = LlmConfigKeys.agentKey(AgentModelConfig.DEV, LlmConfigKeys.AGENT_FIELD_TEMPERATURE);
    private static final String DEV_EXTRA_BODY_KEY = LlmConfigKeys.agentKey(AgentModelConfig.DEV, LlmConfigKeys.AGENT_FIELD_EXTRA_BODY);
    private static final String PO_URL_KEY = LlmConfigKeys.agentKey(AgentModelConfig.PO, LlmConfigKeys.AGENT_FIELD_URL);
    private static final String PO_API_KEY_KEY = LlmConfigKeys.agentKey(AgentModelConfig.PO, LlmConfigKeys.AGENT_FIELD_API_KEY);
    private static final String PO_MODEL_KEY = LlmConfigKeys.agentKey(AgentModelConfig.PO, LlmConfigKeys.AGENT_FIELD_MODEL);
    private static final String PO_THINK_KEY = LlmConfigKeys.agentKey(AgentModelConfig.PO, LlmConfigKeys.AGENT_FIELD_THINK);
    private static final String PO_TEMPERATURE_KEY = LlmConfigKeys.agentKey(AgentModelConfig.PO, LlmConfigKeys.AGENT_FIELD_TEMPERATURE);
    private static final String PO_EXTRA_BODY_KEY = LlmConfigKeys.agentKey(AgentModelConfig.PO, LlmConfigKeys.AGENT_FIELD_EXTRA_BODY);
    private static final String DEV_TOOLS_KEY = LlmConfigKeys.agentKey(AgentModelConfig.DEV, LlmConfigKeys.AGENT_FIELD_TOOLS);
    private static final String PO_TOOLS_KEY = LlmConfigKeys.agentKey(AgentModelConfig.PO, LlmConfigKeys.AGENT_FIELD_TOOLS);
    private static final String PLAN_TOOLS_KEY = LlmConfigKeys.agentKey(AgentModelConfig.PLAN, LlmConfigKeys.AGENT_FIELD_TOOLS);

    // the section's field captions in binding order — the section's own wording, not a test label
    private static final String URL_LABEL = "URL (empty = inherit base):";
    private static final String API_KEY_LABEL = "API Key (empty = inherit base):";
    private static final String MODEL_LABEL = "Model:";
    private static final String THINK_LABEL = "Think:";
    private static final String TEMPERATURE_LABEL = "Temperature (empty = unset):";
    private static final String EXTRA_BODY_LABEL = "Extra body (JSON):";
    private static final String TOOLS_LABEL = "Tools (CSV, empty = all):";

    /**
     * A tool-carrying section under the OpenAI base fixture: url · key · model(+refresh) · think ·
     * temperature · extra body(+cache hint, + the hidden status Line, hence the empty caption) ·
     * tools(+preview button).
     */
    private static final List<String> SECTION_FIELDS_WITH_TOOLS = List.of(URL_LABEL, API_KEY_LABEL, MODEL_LABEL,
            THINK_LABEL, TEMPERATURE_LABEL, EXTRA_BODY_LABEL, SwtUi.EXTRA_BODY_CACHE_HINT, "", TOOLS_LABEL);

    /** The same section without the tools field and its preview button (D10: compact never sends tools). */
    private static final List<String> SECTION_FIELDS_WITHOUT_TOOLS = List.of(URL_LABEL, API_KEY_LABEL, MODEL_LABEL,
            THINK_LABEL, TEMPERATURE_LABEL, EXTRA_BODY_LABEL, SwtUi.EXTRA_BODY_CACHE_HINT, "");

    private static final List<String> KEYS = List.of(PeonConstants.PREF_PROVIDER_TYPE, PeonConstants.PREF_URL,
            PeonConstants.PREF_API_KEY, PeonConstants.PREF_MODEL, DEV_THINK_KEY, DEV_TEMPERATURE_KEY,
            DEV_EXTRA_BODY_KEY, PO_URL_KEY, PO_API_KEY_KEY, PO_MODEL_KEY, PO_THINK_KEY, PO_TEMPERATURE_KEY,
            PO_EXTRA_BODY_KEY, DEV_TOOLS_KEY, PO_TOOLS_KEY, PLAN_TOOLS_KEY);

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
        // Fixture VOR the page build: base keys (OpenAI · dead URL · empty key · fixture model)
        // + dev default slot set (owned by the basic page — must survive an advanced OK) + a
        // stale PO url (must be overwritten by the typed value on OK)
        var store = new EclipseLlmConfigStore(prefs);
        store.put(PeonConstants.PREF_PROVIDER_TYPE, "OPEN_AI");
        store.put(PeonConstants.PREF_URL, "http://127.0.0.1:1");
        store.put(PeonConstants.PREF_API_KEY, "");
        store.put(PeonConstants.PREF_MODEL, "fixture-model");
        store.put(DEV_THINK_KEY, "low");
        store.put(DEV_TEMPERATURE_KEY, "0.5");
        store.put(DEV_EXTRA_BODY_KEY, "{\"dev\":true}");
        store.put(PO_URL_KEY, "http://stale-po:11111");
        store.remove(PO_API_KEY_KEY);
        store.remove(PO_MODEL_KEY);
        store.remove(PO_THINK_KEY);
        store.remove(PO_TEMPERATURE_KEY);
        store.remove(PO_EXTRA_BODY_KEY);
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

    // UC-DEF-10
    @Test
    public void performOkWritesOnlySlotKeys() {
        // GIVEN the advanced page is built (fixture: base keys + dev slot set, stale PO url)
        var page = ui(() -> buildPage());
        var grid = ui(() -> sectionGrid(page, "PO agent (Jon)"));
        // THEN the PO section carries url/key/model+refresh/think/temperature/extra body/tools as
        // named fields, in this order
        assertEquals(SECTION_FIELDS_WITH_TOOLS, ui(() -> SwtUi.labelTexts(grid)));
        assertEquals("stale-po must be loaded into the section", "http://stale-po:11111",
                ui(() -> urlText(grid)).getText());

        // WHEN the PO section values change (url/key/model typed, think + temperature + extra body set) and OK is pressed
        ui(() -> {
            urlText(grid).setText("http://127.0.0.1:9/po");
            apiKeyText(grid).setText("sk-po-123");
            modelCombo(grid).setText("po-model");
            var think = thinkCombo(grid);
            var lowIdx = think.indexOf("low");
            assertTrue("the PO think combo must offer 'low'", lowIdx >= 0);
            think.select(lowIdx);
            temperatureText(grid).setText("0.6");
            extraBodyText(grid).setText("{\"po\":true}");
            return null;
        });
        ui(page::performOk);

        // THEN the PO slot keys carry the typed values (the stale url is overwritten)
        assertEquals("http://127.0.0.1:9/po", prefs.get(PO_URL_KEY, null));
        assertEquals("sk-po-123", prefs.get(PO_API_KEY_KEY, null));
        assertEquals("po-model", prefs.get(PO_MODEL_KEY, null));
        assertEquals("low", prefs.get(PO_THINK_KEY, null));
        assertEquals("0.6", prefs.get(PO_TEMPERATURE_KEY, null));
        assertEquals("{\"po\":true}", prefs.get(PO_EXTRA_BODY_KEY, null));

        // AND the base keys are UNCHANGED (fixture values — the basic page is the sole owner)
        assertEquals("OPEN_AI", prefs.get(PeonConstants.PREF_PROVIDER_TYPE, null));
        assertEquals("http://127.0.0.1:1", prefs.get(PeonConstants.PREF_URL, null));
        assertEquals("", prefs.get(PeonConstants.PREF_API_KEY, null));
        assertEquals("fixture-model", prefs.get(PeonConstants.PREF_MODEL, null));

        // AND the dev default slot is UNCHANGED (no write path from this page)
        assertEquals("low", prefs.get(DEV_THINK_KEY, null));
        assertEquals("0.5", prefs.get(DEV_TEMPERATURE_KEY, null));
        assertEquals("{\"dev\":true}", prefs.get(DEV_EXTRA_BODY_KEY, null));
    }

    // UC-ATC-5
    @Test
    public void performOkPersistsToolsPerSection() {
        // GIVEN the advanced page is built (fixture: no stored tools)
        var page = ui(() -> buildPage());
        var poGrid = ui(() -> sectionGrid(page, "PO agent (Jon)"));
        var planGrid = ui(() -> sectionGrid(page, "Plan agent"));
        var compactGrid = ui(() -> sectionGrid(page, "Compact agent"));

        // THEN each section shows its fields as named lists — and the difference between them is
        // the tools field: PO has one, compact must not (D10: CompactService never sends tools,
        // an inert field there would lie)
        var poFields = ui(() -> SwtUi.labelTexts(poGrid));
        var compactFields = ui(() -> SwtUi.labelTexts(compactGrid));
        assertEquals(SECTION_FIELDS_WITH_TOOLS, poFields);
        assertEquals(SECTION_FIELDS_WITHOUT_TOOLS, compactFields);
        assertTrue("the PO section carries the tools field", poFields.contains(TOOLS_LABEL));
        assertFalse("the compact section must carry no tools field, fields here: " + compactFields,
                compactFields.contains(TOOLS_LABEL));

        // WHEN each section's tools field is typed and OK is pressed
        ui(() -> {
            toolsText(poGrid).setText("eclipse");
            toolsText(planGrid).setText("*, !debugJava*");
            return null;
        });
        ui(page::performOk);

        // THEN each slot carries its own raw value (per-slot keys, no cross-write)
        assertEquals("eclipse", prefs.get(PO_TOOLS_KEY, null));
        assertEquals("*, !debugJava*", prefs.get(PLAN_TOOLS_KEY, null));
        assertNull("dev tools are owned by the basic page", prefs.get(DEV_TOOLS_KEY, null));
    }

    // R-ATC-9
    @Test
    public void performOkRejectsBareBang() {
        // GIVEN the fixture stores PO tools and the page records the validation error
        var store = new EclipseLlmConfigStore(prefs);
        store.put(PO_TOOLS_KEY, "eclipse");
        final String[] error = new String[1];
        var page = ui(() -> buildPage(new AiAdvancedPreferenceView() {
            @Override
            protected void showToolsError(String message) {
                error[0] = message;
            }
        }));
        var poGrid = ui(() -> sectionGrid(page, "PO agent (Jon)"));
        ui(() -> {
            toolsText(poGrid).setText("!");
            return null;
        });

        // WHEN OK is pressed with a bare '!' in the PO tools field
        var ok = ui(page::performOk);

        // THEN the save is refused (the error names the section) and the store is UNCHANGED
        assertFalse("performOk must refuse a bare '!'", ok);
        assertNotNull("the error must be reported", error[0]);
        assertTrue("the error must name the PO section, was: " + error[0], error[0].contains("PO agent (Jon)"));
        assertEquals("eclipse", prefs.get(PO_TOOLS_KEY, null));
        assertNull("no slot key may be written at all", prefs.get(PO_MODEL_KEY, null));
    }

    // --- helpers ---

    /** UI-thread only. Builds the page into the test shell (like a preference dialog would). */
    private AiAdvancedPreferenceView buildPage() {
        return buildPage(new AiAdvancedPreferenceView());
    }

    /** UI-thread only. Builds the given page into the test shell (seam subclasses record dialogs). */
    private AiAdvancedPreferenceView buildPage(AiAdvancedPreferenceView page) {
        page.createControl(shell);
        return page;
    }

    /** UI-thread only. The per-agent section composite inside the given titled group. */
    private static Composite sectionGrid(AiAdvancedPreferenceView page, String groupTitle) {
        var group = findGroup(page.getControl(), groupTitle);
        assertNotNull("section group not found: " + groupTitle, group);
        assertEquals("the section group must hold exactly one section composite", 1, group.getChildren().length);
        return (Composite) group.getChildren()[0];
    }

    private static Group findGroup(Control root, String title) {
        if (root instanceof Group g && title.equals(g.getText())) {
            return g;
        }
        if (root instanceof Composite composite) {
            for (var child : composite.getChildren()) {
                var found = findGroup(child, title);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    // the section's fields, by caption — see the class Javadoc for why not by index

    private static Text urlText(Composite section) {
        return SwtUi.controlAfter(section, URL_LABEL, Text.class);
    }

    private static Text apiKeyText(Composite section) {
        return SwtUi.controlAfter(section, API_KEY_LABEL, Text.class);
    }

    private static Combo modelCombo(Composite section) {
        return SwtUi.controlAfter(section, MODEL_LABEL, Combo.class);
    }

    private static Combo thinkCombo(Composite section) {
        return SwtUi.controlAfter(section, THINK_LABEL, Combo.class);
    }

    private static Text temperatureText(Composite section) {
        return SwtUi.controlAfter(section, TEMPERATURE_LABEL, Text.class);
    }

    private static Text extraBodyText(Composite section) {
        return SwtUi.controlAfter(section, EXTRA_BODY_LABEL, Text.class);
    }

    /** UI-thread only. The section's tools field — absent in the compact section. */
    private static Text toolsText(Composite section) {
        return SwtUi.controlAfter(section, TOOLS_LABEL, Text.class);
    }
}
