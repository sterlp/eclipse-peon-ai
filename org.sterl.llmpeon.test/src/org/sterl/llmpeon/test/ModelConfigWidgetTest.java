package org.sterl.llmpeon.test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Text;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.sterl.llmpeon.ai.AiProvider;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.ai.ModelListCache;
import org.sterl.llmpeon.parts.config.widgets.ModelConfigWidget;
import org.sterl.llmpeon.provider.LlmProviders;
import org.sterl.llmpeon.provider.ThinkSupport;

/**
 * Workbench-display test for the basic page's {@link ModelConfigWidget}: the widget is a
 * controller that builds its fields directly into the 2-column parent grid, so the helpers look
 * them up by their field caption ({@link SwtUi#controlAfter}) instead of by a child index — a
 * field added or moved in the grid then fails with its name, not as a shifted position.
 * Display/Shell lifecycle, the Assume-skip and UI-thread access come from
 * {@link AbstractSwtUiTest}.
 *
 * <p>Every field list is provider-bound: the think form and the extra-body gate toggle the same
 * controls via {@code GridData.exclude} (created once, never disposed), so a gated-off field is
 * still a child of the grid and shows up in {@link SwtUi#labelTexts} while staying out of
 * {@link SwtUi#renderedLabelTexts}.</p>
 */
public class ModelConfigWidgetTest extends AbstractSwtUiTest {

    private static final long WAIT_TIMEOUT_MS = 5_000;
    private static final long SETTLE_MS = 2_000;

    // the grid's field captions — the widget's own wording, not a test label
    private static final String PROVIDER_LABEL = "Provider Type:";
    private static final String URL_LABEL = "URL (incl. port):";
    private static final String API_KEY_LABEL = "API Key:";
    private static final String MODEL_LABEL = "Model:";
    private static final String THINK_LABEL = "Think (Default):";
    private static final String THINK_FREE_TEXT_LABEL = "Think (Default, empty = unset):";
    private static final String TEMPERATURE_LABEL = "Temperature (empty = unset):";
    private static final String EXTRA_BODY_LABEL = "Extra body (JSON):";

    /** What the grid renders for a toggle provider without extra-body support (Ollama). */
    private static final List<String> FIELDS_RENDERED_TOGGLE = List.of(PROVIDER_LABEL, URL_LABEL, API_KEY_LABEL,
            MODEL_LABEL, THINK_LABEL, TEMPERATURE_LABEL);

    /** The same grid's child captions — plus the created-but-excluded extra body and status line. */
    private static final List<String> FIELDS_CHILDREN_TOGGLE = List.of(PROVIDER_LABEL, URL_LABEL, API_KEY_LABEL,
            MODEL_LABEL, THINK_LABEL, TEMPERATURE_LABEL, EXTRA_BODY_LABEL, SwtUi.EXTRA_BODY_CACHE_HINT, "");

    /** A provider with extra-body support (OpenAI) renders the extra-body field and its cache hint. */
    private static final List<String> FIELDS_RENDERED_EXTRA_BODY = List.of(PROVIDER_LABEL, URL_LABEL, API_KEY_LABEL,
            MODEL_LABEL, THINK_LABEL, TEMPERATURE_LABEL, EXTRA_BODY_LABEL, SwtUi.EXTRA_BODY_CACHE_HINT);

    /** A provider with neither think nor extra-body support (Gemini). */
    private static final List<String> FIELDS_RENDERED_NONE = List.of(PROVIDER_LABEL, URL_LABEL, API_KEY_LABEL,
            MODEL_LABEL, TEMPERATURE_LABEL);

    @Before
    public void setUp() {
        ModelListCache.instance().clear();
    }

    @After
    public void tearDown() {
        ModelListCache.instance().clear();
    }

    // UC-MCW-1
    @Test
    public void showsConnectionFieldset() {
        // GIVEN a widget in a 2-column grid with an Ollama connection loaded
        var built = ui(() -> newWidget(() -> LlmConfig.newOllama("mock-model"),
                new ModelConfigWidget.ConnectionValues(AiProvider.OLLAMA, "http://127.0.0.1:11434", "secret",
                        "false", "mock-model", null, null)));

        // THEN it shows exactly provider · url · ping · key · model+refresh · think · temperature —
        // the named list is the claim: each field once, in that order
        assertEquals(FIELDS_RENDERED_TOGGLE, ui(() -> SwtUi.renderedLabelTexts(built.parent())));
        ui(() -> {
            var provider = providerCombo(built.parent());
            assertTrue("provider combo must be read-only", (provider.getStyle() & SWT.READ_ONLY) != 0);
            assertEquals(9, provider.getItemCount());
            assertEquals("OpenAI (llama.cpp, unsloth, OmniRoute)", provider.getItem(0));
            assertEquals("Ping", controlAfter(built.parent(), URL_LABEL, Button.class).getText());
            assertEquals("Refresh", controlAfter(built.parent(), MODEL_LABEL, Button.class).getText());
            var model = modelCombo(built.parent());
            assertTrue("model combo must be editable (no SWT.READ_ONLY)", (model.getStyle() & SWT.READ_ONLY) == 0);
            assertEquals("mock-model", model.getText());
            assertArrayEquals(new String[] { "", "true", "false" }, thinkCombo(built.parent()).getItems());
            assertEquals("false", thinkCombo(built.parent()).getText());
            return null;
        });

        // AND the excluded extras are still children of the grid — created once, toggled per form,
        // never disposed: the extra-body block and the status line sit in the child captions while
        // the rendered list above stays without them
        assertEquals(FIELDS_CHILDREN_TOGGLE, ui(() -> SwtUi.labelTexts(built.parent())));
        assertTrue("the think free-string variant must exist but stay excluded for a toggle provider",
                ui(() -> SwtUi.isExcluded(thinkText(built.parent()))));
    }

    // UC-MCW-7
    @Test
    public void thinkFieldFollowsProviderChange() {
        // GIVEN the widget shows Ollama (toggle) with think "false"
        var built = ui(() -> newWidget(() -> LlmConfig.newOllama("mock-model"),
                new ModelConfigWidget.ConnectionValues(AiProvider.OLLAMA, "http://127.0.0.1:11434", null, "false",
                        "mock-model", null, null)));
        assertEquals("false", ui(() -> thinkCombo(built.parent()).getText()));

        // WHEN the provider changes to OpenAI (fixed values list) via the combo selection
        ui(() -> {
            selectProvider(built.parent(), "OpenAI (llama.cpp, unsloth, OmniRoute)");
            return null;
        });

        // THEN the think field immediately renders the real OpenAI values (no off/auto, UC-THINK-11)
        // and the non-matching legacy value is kept verbatim (no whitelist, ADR-0064)
        var expectedItems = ((ThinkSupport.Values) LlmProviders.of(AiProvider.OPEN_AI).thinkSupport()).values();
        assertArrayEquals(expectedItems.toArray(String[]::new), ui(() -> thinkCombo(built.parent()).getItems()));
        assertEquals("legacy value kept verbatim, no whitelist", "false", ui(() -> thinkCombo(built.parent()).getText()));
        assertEquals("false", ui(built.widget()::getValues).think());

        // WHEN a listed value is chosen and the provider changes to LM Studio (free string)
        ui(() -> {
            thinkCombo(built.parent()).select(thinkCombo(built.parent()).indexOf("low"));
            return null;
        });
        ui(() -> {
            selectProvider(built.parent(), "LM Studio (OpenAI-compatible)");
            return null;
        });

        // THEN the free-string field carries the value verbatim
        assertEquals("low", ui(() -> thinkText(built.parent()).getText()));

        // WHEN the provider changes to Gemini (no think support)
        ui(() -> {
            selectProvider(built.parent(), "Google Gemini");
            return null;
        });

        // THEN the think field is gone entirely (caption not rendered, combo + text both excluded)
        // and the last visible value is preserved (hidden ≠ delete, R-DEF-11)
        assertEquals(FIELDS_RENDERED_NONE, ui(() -> SwtUi.renderedLabelTexts(built.parent())));
        assertTrue("the think combo must be excluded, not disposed",
                ui(() -> SwtUi.isExcluded(thinkCombo(built.parent()))));
        assertTrue("the think text must be excluded, not disposed",
                ui(() -> SwtUi.isExcluded(thinkText(built.parent()))));
        assertEquals("low", ui(built.widget()::getValues).think());

        // WHEN the provider changes back to Ollama, a toggle value is set, then LM Studio again
        ui(() -> {
            selectProvider(built.parent(), "Ollama");
            return null;
        });
        ui(() -> {
            thinkCombo(built.parent()).setText("true");
            return null;
        });
        ui(() -> {
            selectProvider(built.parent(), "LM Studio (OpenAI-compatible)");
            return null;
        });

        // THEN the toggle value is carried over verbatim into the free-string field
        assertEquals("true", ui(() -> thinkText(built.parent()).getText()));
    }

    // UC-DEF-11
    @Test
    public void extraBodyFieldFollowsProviderChangeLive() {
        // GIVEN a widget with Ollama (no extra-body support → the field is hidden)
        var built = ui(() -> newWidget(() -> LlmConfig.newOllama("mock-model"),
                new ModelConfigWidget.ConnectionValues(AiProvider.OLLAMA, "http://127.0.0.1:11434", null, "false",
                        "mock-model", null, null)));

        // WHEN the provider changes to OpenAI (extra-body capable) via the combo selection
        ui(() -> {
            selectProvider(built.parent(), "OpenAI (llama.cpp, unsloth, OmniRoute)");
            return null;
        });

        // THEN the extra-body field is immediately visible (label · multi-text · examples row) without Apply
        assertEquals(FIELDS_RENDERED_EXTRA_BODY, ui(() -> SwtUi.renderedLabelTexts(built.parent())));
        assertTrue("extra-body field must be multi-line",
                ui(() -> (controlAfter(built.parent(), EXTRA_BODY_LABEL, Text.class).getStyle() & SWT.MULTI) != 0));
        assertFalse("the examples row renders with the field",
                ui(() -> SwtUi.isExcluded(examplesRow(built.parent()))));

        // WHEN a value is typed and the provider changes to Gemini (no extra-body support)
        ui(() -> {
            extraBodyText(built.parent()).setText("{\"a\":1}");
            return null;
        });
        ui(() -> {
            selectProvider(built.parent(), "Google Gemini");
            return null;
        });

        // THEN the field is hidden again but the typed value survives in the values (hidden ≠ delete)
        assertEquals(FIELDS_RENDERED_NONE, ui(() -> SwtUi.renderedLabelTexts(built.parent())));
        assertEquals("{\"a\":1}", ui(built.widget()::getValues).extraBody());

        // WHEN the provider changes back to OpenAI
        ui(() -> {
            selectProvider(built.parent(), "OpenAI (llama.cpp, unsloth, OmniRoute)");
            return null;
        });

        // THEN the value is back in the field
        assertEquals("{\"a\":1}", ui(() -> extraBodyText(built.parent()).getText()));
    }

    // UC-DEF-11
    @Test
    public void hiddenThinkSurvivesNoneProvider() {
        // GIVEN the widget shows Ollama (toggle) with think "false"
        var built = ui(() -> newWidget(() -> LlmConfig.newOllama("mock-model"),
                new ModelConfigWidget.ConnectionValues(AiProvider.OLLAMA, "http://127.0.0.1:11434", null, "false",
                        "mock-model", null, null)));

        // WHEN the provider changes to Gemini (no think support → the field is hidden)
        ui(() -> {
            selectProvider(built.parent(), "Google Gemini");
            return null;
        });

        // THEN the hidden value survives in the values (not "" — hidden ≠ delete)
        assertEquals("false", ui(built.widget()::getValues).think());

        // WHEN the provider changes back to Ollama
        ui(() -> {
            selectProvider(built.parent(), "Ollama");
            return null;
        });

        // THEN the value is back in the field
        assertEquals("false", ui(() -> thinkCombo(built.parent()).getText()));
    }

    // UC-DEF-11
    @Test
    public void thinkKeptVerbatimByListSwitchSurvivesNoneTransition() {
        // GIVEN the widget shows OpenAI (fixed values list) with think "high"
        var built = ui(() -> newWidget(() -> LlmConfig.newConfig(AiProvider.OPEN_AI, "gpt-4o", "http://127.0.0.1:1/v1"),
                new ModelConfigWidget.ConnectionValues(AiProvider.OPEN_AI, "http://127.0.0.1:1/v1", null, "high",
                        "gpt-4o", null, null)));
        assertEquals("high", ui(() -> thinkCombo(built.parent()).getText()));

        // WHEN the provider changes to Anthropic (fixed values list without "high")
        ui(() -> {
            selectProvider(built.parent(), "Anthropic Claude");
            return null;
        });

        // THEN the value is kept verbatim (no whitelist, ADR-0064 — no clearing, no silent replacement)
        assertEquals("verbatim, no whitelist (ADR-0064)", "high", ui(() -> thinkCombo(built.parent()).getText()));

        // WHEN the provider changes to Gemini (no think support → the field is hidden) and the
        // values are read for saving
        ui(() -> {
            selectProvider(built.parent(), "Google Gemini");
            return null;
        });

        // THEN think survives the hidden transition (hidden ≠ delete, R-DEF-11)
        assertEquals("high", ui(built.widget()::getValues).think());
    }

    // UC-MCW-2
    @Test
    public void reloadUsesLiveWidgetValues() {
        // GIVEN the base ("store state") points at a dead URL and the widget holds the live mock-server URL (typed, no Apply)
        var built = ui(() -> newWidget(
                () -> LlmConfig.newConfig(AiProvider.OPEN_AI, "gpt-4o", "http://127.0.0.1:1/v1"),
                new ModelConfigWidget.ConnectionValues(null, null, null, "", "gpt-4o", null, null)));
        ui(() -> {
            urlText(built.parent()).setText(mockLlmServer.getUrl());
            return null;
        });

        // WHEN the user presses Refresh → THEN the list comes from the mock server (widget identity wins)
        ui(() -> {
            clickRefresh(built.parent());
            return null;
        });
        waitUntil(() -> ui(() -> modelCombo(built.parent()).getItems().length) > 0, "model list not applied");
        assertArrayEquals(new String[] { "gpt-4o", "mock-model" }, ui(() -> modelCombo(built.parent()).getItems()));

        // AND the other way: a live base with a dead URL typed in the widget → no list (widget identity still wins)
        var builtDead = ui(() -> newWidget(() -> mockLlmServer.newConfig("gpt-4o"),
                new ModelConfigWidget.ConnectionValues(null, null, null, "", "gpt-4o", null, null)));
        ui(() -> {
            urlText(builtDead.parent()).setText("http://127.0.0.1:1/v1");
            return null;
        });
        ui(() -> {
            builtDead.widget().fetchModels();
            return null;
        });
        sleep(SETTLE_MS); // the failing round-trip + apply settles well within this window
        assertEquals("no list from the typed dead URL (a base-identity fetch would have listed the mock's models)",
                0, (int) ui(() -> modelCombo(builtDead.parent()).getItems().length));
        assertEquals("typed model kept verbatim", "gpt-4o", ui(builtDead.widget()::getValues).model());
    }

    // UC-MCW-5
    @Test
    public void pingUsesLiveWidgetUrl() {
        // GIVEN the base points at a dead URL (irrelevant) and the widget holds the live mock-server URL
        var built = ui(() -> newWidget(
                () -> LlmConfig.newConfig(AiProvider.OPEN_AI, "gpt-4o", "http://127.0.0.1:1/v1"), null));
        ui(() -> {
            urlText(built.parent()).setText(mockLlmServer.getUrl());
            return null;
        });

        // WHEN the ping is computed → THEN reachable, with the widget's URL
        var ok = ui(built.widget()::computePing);
        assertTrue("ping must reach the typed mock URL", ok.reachable());
        assertEquals(mockLlmServer.getUrl(), ok.url());

        // AND a dead widget URL is unreachable
        ui(() -> {
            urlText(built.parent()).setText("http://127.0.0.1:1/v1");
            return null;
        });
        var dead = ui(built.widget()::computePing);
        assertFalse("dead typed URL must not be reachable", dead.reachable());
        assertEquals("http://127.0.0.1:1/v1", dead.url());
    }

    // UC-DEF-8
    @Test
    public void showsTemperatureFieldAfterThink() {
        // GIVEN a widget with an Ollama connection loaded (think = toggle form)
        var built = ui(() -> newWidget(() -> LlmConfig.newOllama("mock-model"),
                new ModelConfigWidget.ConnectionValues(AiProvider.OLLAMA, "http://127.0.0.1:11434", "secret", "false",
                        "mock-model", null, null)));

        // THEN the temperature field sits right after the think field (binding 6) and is rendered
        // (no provider gate — request-level like think, R-T5): the ordered list names it directly
        // behind think, and its control is never excluded
        assertEquals(FIELDS_RENDERED_TOGGLE, ui(() -> SwtUi.renderedLabelTexts(built.parent())));
        assertFalse("temperature is never provider-gated",
                ui(() -> SwtUi.isExcluded(temperatureText(built.parent()))));
    }

    // UC-DEF-8
    @Test
    public void temperatureRoundTripsThroughValues() {
        // GIVEN a widget loaded with a temperature
        var built = ui(() -> newWidget(() -> LlmConfig.newOllama("mock-model"),
                new ModelConfigWidget.ConnectionValues(AiProvider.OLLAMA, "http://127.0.0.1:11434", null, "false",
                        "mock-model", "0.7", null)));

        // THEN the value round-trips load → getValues
        assertEquals("0.7", ui(built.widget()::getValues).temperature());

        // WHEN the field is cleared
        ui(() -> {
            temperatureText(built.parent()).setText("");
            return null;
        });

        // THEN getValues returns null (empty = unset)
        assertNull(ui(built.widget()::getValues).temperature());
    }

    // --- helpers ---

    /** The widget plus the 2-column parent grid it builds into. */
    private record BuiltWidget(Composite parent, ModelConfigWidget widget) {}

    /** UI-thread only. Like the production caller: the widget builds into a 2-column grid. */
    private BuiltWidget newWidget(Supplier<LlmConfig> base, ModelConfigWidget.ConnectionValues values) {
        var parent = new Composite(shell, SWT.NONE);
        parent.setLayout(new GridLayout(2, false));
        var widget = new ModelConfigWidget(parent, "test", base);
        widget.load(values);
        return new BuiltWidget(parent, widget);
    }

    /** UI-thread only. The real combo selection trigger: select + Selection event (like a user pick). */
    private static void selectProvider(Composite parent, String label) {
        var combo = providerCombo(parent);
        var idx = combo.indexOf(label);
        if (idx < 0) fail("no provider entry labeled '" + label + "'");
        combo.select(idx);
        combo.notifyListeners(SWT.Selection, null);
    }

    /** UI-thread only. The widget's Refresh button (the control after the model combo). */
    private static void clickRefresh(Composite parent) {
        controlAfter(parent, MODEL_LABEL, Button.class).notifyListeners(SWT.Selection, null);
    }

    // the grid's fields, by caption — see the class Javadoc for why not by index

    private static Combo providerCombo(Composite parent) {
        return controlAfter(parent, PROVIDER_LABEL, Combo.class);
    }

    private static Text urlText(Composite parent) {
        return controlAfter(parent, URL_LABEL, Text.class);
    }

    private static Combo modelCombo(Composite parent) {
        return controlAfter(parent, MODEL_LABEL, Combo.class);
    }

    /** UI-thread only. The think combo — created once, so its slot is stable (field 5 of the order). */
    private static Combo thinkCombo(Composite parent) {
        return controlAfter(parent, thinkCaption(parent), Combo.class);
    }

    /** UI-thread only. The think free-string field — created once, toggled per form. */
    private static Text thinkText(Composite parent) {
        return controlAfter(parent, thinkCaption(parent), Text.class);
    }

    /** The think caption currently in effect — the label text follows the provider's think form. */
    private static String thinkCaption(Composite parent) {
        var texts = SwtUi.labelTexts(parent);
        if (texts.contains(THINK_LABEL)) {
            return THINK_LABEL;
        }
        if (texts.contains(THINK_FREE_TEXT_LABEL)) {
            return THINK_FREE_TEXT_LABEL;
        }
        throw new AssertionError("no think field in " + texts);
    }

    /** UI-thread only. The temperature field — created once, always rendered (no provider gate). */
    private static Text temperatureText(Composite parent) {
        return controlAfter(parent, TEMPERATURE_LABEL, Text.class);
    }

    /** UI-thread only. The extra-body field — created once, gated live per provider (R-DEF-11). */
    private static Text extraBodyText(Composite parent) {
        return controlAfter(parent, EXTRA_BODY_LABEL, Text.class);
    }

    /** UI-thread only. The extra-body examples row below the field — created once, gated with it. */
    private static Composite examplesRow(Composite parent) {
        return controlAfter(parent, EXTRA_BODY_LABEL, Composite.class);
    }

    /** UI-thread only. The control belonging to the given field caption. */
    private static <T extends Control> T controlAfter(Composite parent, String labelText, Class<T> type) {
        return SwtUi.controlAfter(parent, labelText, type);
    }

    private void waitUntil(BooleanSupplier condition, String timeoutMessage) {
        long deadline = System.currentTimeMillis() + WAIT_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) return;
            if (Display.getCurrent() != null) {
                while (display.readAndDispatch()) {
                    // Drain UI updates posted by the background model-fetch job.
                }
            }
            sleep(50);
        }
        fail(timeoutMessage + " (after " + WAIT_TIMEOUT_MS + "ms)");
    }
}
