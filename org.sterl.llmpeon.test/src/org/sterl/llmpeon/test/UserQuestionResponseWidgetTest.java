package org.sterl.llmpeon.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.junit.Test;
import org.sterl.llmpeon.parts.widget.UserQuestionResponseWidget;

/**
 * Workbench-display test for the answer buttons of {@link UserQuestionResponseWidget}
 * (R-UI2/R-UI3, org.sterl.llmpeon/docs/user-question-tool-design.md): a click submits exactly that
 * answer, once; the edit button moves the <b>full</b> answer into the text field with the caret at
 * its end and submits nothing; answers longer than three lines are truncated with an ellipsis and
 * keep the full text in their tooltip, while the edit button's tooltip stays "Edit answer".
 *
 * <p>The answer buttons are looked up by their position inside the answer row, never by tooltip —
 * the tooltip is itself part of the contract under test. Programmatic {@code notifyListeners}
 * stands in for the click ({@code setSelection} fires no {@code SWT.Selection}); focus after the
 * edit is verified by hand, it needs an active shell the harness does not provide.</p>
 *
 * <p>Headless runs skip these tests ({@link AbstractSwtUiTest}) — a PDE launch with a workbench is
 * the only way to execute them.</p>
 */
public class UserQuestionResponseWidgetTest extends AbstractSwtUiTest {

    /** Three short lines: fits the three-line cap and any usable width — must stay untouched. */
    private static final String THREE_LINES = "alpha\nbravo\ncharlie";
    /**
     * Four short lines: everything fits width-wise, so only the three-line cap can cut this one.
     * Without it a raised {@code MAX_ANSWER_LINES} would stay unnoticed — the fixtures below are cut
     * by width as well and would look identical either way.
     */
    private static final String FOUR_SHORT_LINES = "alpha\nbravo\ncharlie\ndelta";
    /** Five lines, three of them absurdly wide: cut by line count and by width, on every width. */
    private static final String FIVE_LONG_LINES =
            "alpha\nbravo\n" + "M".repeat(120) + "\n" + "M".repeat(120) + "\n" + "M".repeat(120);
    /** A single line no widget will ever fit: cut by width. */
    private static final String ONE_HUGE_LINE = "M".repeat(4000);

    // R-UI2
    @Test
    public void answerClickSubmitsFullAnswerOnce() {
        var submitted = new ArrayList<String>();
        var doneCount = new AtomicInteger();

        // GIVEN two predefined answers, the second one cut to three lines on its button
        var fixture = ui(() -> showQuestion(List.of("no", FIVE_LONG_LINES), submitted::add,
                doneCount::incrementAndGet));
        try {
            var buttonText = ui(() -> answerButton(fixture.widget(), 1).getText());

            // WHEN the user clicks that answer button — and clicks it again while it stays visible
            ui(() -> {
                click(answerButton(fixture.widget(), 1));
                click(answerButton(fixture.widget(), 1));
                return null;
            });

            // THEN the tool got the FULL answer, not the cut button text, and only once
            assertEquals(List.of(FIVE_LONG_LINES), submitted);
            assertEquals("the question must be closed exactly once", 1, doneCount.get());
            // guard: without a cut button text the assertion above would prove nothing
            assertTrue("fixture must cut the answer on its button, got: " + buttonText,
                    buttonText.endsWith("…"));
        } finally {
            ui(() -> dispose(fixture));
        }
    }

    // R-UI2
    @Test
    public void editButtonMovesFullAnswerToFieldWithCaretAtEnd() {
        var submitted = new ArrayList<String>();
        var doneCount = new AtomicInteger();

        // GIVEN a cut answer with an edit button beside it
        var fixture = ui(() -> showQuestion(List.of(FIVE_LONG_LINES, "yes"), submitted::add,
                doneCount::incrementAndGet));
        try {
            var buttonText = ui(() -> answerButton(fixture.widget(), 0).getText());

            // WHEN the user presses the edit button
            ui(() -> {
                click(editButton(fixture.widget(), 0));
                return null;
            });
            var fieldText = ui(() -> textField(fixture.widget()).getText());
            int caretOffset = ui(() -> textField(fixture.widget()).getCaretOffset());

            // THEN the full answer sits in the text field, caret behind its last character
            assertEquals("the edit button must move the FULL answer, not the cut button text",
                    FIVE_LONG_LINES, fieldText);
            assertEquals("the caret must sit at the end of the moved answer", FIVE_LONG_LINES.length(),
                    caretOffset);
            // AND nothing is submitted — the user is still editing
            assertTrue("edit must not submit an answer", submitted.isEmpty());
            assertEquals("edit must not close the question", 0, doneCount.get());
            assertTrue("fixture must cut the answer on its button, got: " + buttonText,
                    buttonText.endsWith("…"));
        } finally {
            ui(() -> dispose(fixture));
        }
    }

    // R-UI2
    @Test
    public void editButtonTooltipIsExactlyEditAnswer() {
        var submitted = new ArrayList<String>();

        // GIVEN one answer shown in full and one cut
        var fixture = ui(() -> showQuestion(List.of("Ja", FIVE_LONG_LINES), submitted::add, () -> {}));
        try {
            var editTipOfShort = ui(() -> editButton(fixture.widget(), 0).getToolTipText());
            var editTipOfLong = ui(() -> editButton(fixture.widget(), 1).getToolTipText());
            var answerTipOfShort = ui(() -> answerButton(fixture.widget(), 0).getToolTipText());
            var answerTipOfLong = ui(() -> answerButton(fixture.widget(), 1).getToolTipText());

            // THEN every edit button says exactly "Edit answer" — an icon button needs its label
            assertEquals("Edit answer", editTipOfShort);
            assertEquals("Edit answer", editTipOfLong);
            // AND only the cut answer button points at the full text via tooltip
            assertNull("an answer shown in full must carry no tooltip, got: " + answerTipOfShort,
                    answerTipOfShort);
            assertEquals(FIVE_LONG_LINES, answerTipOfLong);
            assertTrue("building the widget must not submit anything", submitted.isEmpty());
        } finally {
            ui(() -> dispose(fixture));
        }
    }

    // R-UI2, R-UI3
    @Test
    public void longAnswersTruncateToThreeLinesWithTooltip() {
        var submitted = new ArrayList<String>();
        var shownInFull = List.of("Ja", THREE_LINES);
        var cutAtThreeLines = List.of(FOUR_SHORT_LINES, FIVE_LONG_LINES, ONE_HUGE_LINE);

        // GIVEN five answers: one word, exactly three lines, four short lines, five wide lines,
        // one huge single line
        var answers = new ArrayList<>(shownInFull);
        answers.addAll(cutAtThreeLines);
        var fixture = ui(() -> showQuestion(answers, submitted::add, () -> {}));
        try {
            var rendered = ui(() -> render(fixture.widget(), answers));

            // THEN what fits is shown untouched and stays without a tooltip
            for (String answer : shownInFull) {
                assertEquals(answer, rendered.text().get(answer));
                assertNull("an answer shown in full must carry no tooltip, got: "
                        + rendered.tooltip().get(answer), rendered.tooltip().get(answer));
            }

            // THEN everything else ends with an ellipsis, never exceeds three lines, keeps its line
            // breaks, and keeps the full answer reachable through the tooltip
            for (String answer : cutAtThreeLines) {
                var shown = rendered.text().get(answer);
                assertTrue("must be cut with an ellipsis, got: " + shown, shown.endsWith("…"));
                int lines = lineCount(shown);
                assertTrue("at most three lines, got " + lines + " for: " + shown, lines <= 3);
                assertTrue("whole lines must survive the cut, got: " + shown,
                        shown.startsWith(leadingLines(answer, lines - 1)));
                assertEquals("the full answer must stay in the tooltip", answer,
                        rendered.tooltip().get(answer));
            }
            assertTrue("building the widget must not submit anything", submitted.isEmpty());
        } finally {
            ui(() -> dispose(fixture));
        }
    }

    // --- helpers ---

    /** The widget plus its grandparent — the grandparent is the size reference of the cap (R-UI3). */
    private record Fixture(Composite gp, UserQuestionResponseWidget widget) {}

    /** What the answer buttons show, each keyed by the full answer it stands for. */
    private record Rendered(Map<String, String> text, Map<String, String> tooltip) {}

    /**
     * UI-thread only (call inside {@code ui(...)}): nests the widget exactly like
     * {@code AIChatView} — view composite (gp) → inputBlock → question widget — and shows the answers.
     */
    private Fixture showQuestion(List<String> answers, Consumer<String> onAnswer, Runnable onSubmitDone) {
        var gp = new Composite(shell, SWT.NONE);
        gp.setLayout(new FillLayout());
        gp.setSize(600, 500);
        var inputBlock = new Composite(gp, SWT.BORDER);
        var blockLayout = new GridLayout(1, false);
        blockLayout.marginWidth = 0;
        blockLayout.marginHeight = 0;
        blockLayout.verticalSpacing = 0;
        inputBlock.setLayout(blockLayout);

        var widget = new UserQuestionResponseWidget(inputBlock, SWT.NONE, onSubmitDone);
        widget.setLayoutData(new GridData(SWT.FILL, SWT.BOTTOM, true, false));
        gp.layout(true, true);
        widget.showQuestion(answers, onAnswer);
        return new Fixture(gp, widget);
    }

    /** UI-thread only (call inside {@code ui(...)}). */
    private static Object dispose(Fixture fixture) {
        if (!fixture.widget().isDisposed()) fixture.widget().dispose();
        return null;
    }

    /** UI-thread only (call inside {@code ui(...)}). Rows follow the answer order of {@code showQuestion}. */
    private static Rendered render(UserQuestionResponseWidget widget, List<String> answers) {
        var texts = new LinkedHashMap<String, String>();
        var tooltips = new LinkedHashMap<String, String>();
        for (int i = 0; i < answers.size(); i++) {
            var button = answerButton(widget, i);
            texts.put(answers.get(i), button.getText());
            // no List.of here on purpose: "no tooltip" is a null and is itself under test
            tooltips.put(answers.get(i), button.getToolTipText());
        }
        return new Rendered(texts, tooltips);
    }

    /** UI-thread only. A click: {@code setSelection} alone fires no {@code SWT.Selection}. */
    private static void click(Button button) {
        button.notifyListeners(SWT.Selection, new Event());
    }

    /** UI-thread only. The capped, scrollable answer area of the widget. */
    private static ScrolledComposite scroller(UserQuestionResponseWidget widget) {
        for (Control child : widget.getChildren()) {
            if (child instanceof ScrolledComposite scrolled) return scrolled;
        }
        throw new AssertionError("no answer scroller built in " + widget);
    }

    /** UI-thread only. One answer row: {@code getChildren()[0]} is the answer button, {@code [1]} the edit button. */
    private static Composite row(UserQuestionResponseWidget widget, int index) {
        var rows = ((Composite) scroller(widget).getContent()).getChildren();
        if (index >= rows.length) {
            throw new AssertionError("answer row " + index + " missing — widget has " + rows.length + " rows");
        }
        return (Composite) rows[index];
    }

    /** UI-thread only. Located by position in the row, never by tooltip — the tooltip is under test itself. */
    private static Button answerButton(UserQuestionResponseWidget widget, int index) {
        return (Button) row(widget, index).getChildren()[0];
    }

    /** UI-thread only. */
    private static Button editButton(UserQuestionResponseWidget widget, int index) {
        return (Button) row(widget, index).getChildren()[1];
    }

    /** UI-thread only. The {@code StyledText} behind the widget's text input, nested two composites deep. */
    private static StyledText textField(UserQuestionResponseWidget widget) {
        var text = find(widget, StyledText.class);
        if (text == null) throw new AssertionError("no text field in " + widget);
        return text;
    }

    /** UI-thread only. Depth-first lookup. */
    private static <T> T find(Composite parent, Class<T> type) {
        for (Control child : parent.getChildren()) {
            if (type.isInstance(child)) return type.cast(child);
            if (child instanceof Composite nested) {
                T found = find(nested, type);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static int lineCount(String text) {
        return text.split("\n", -1).length;
    }

    /**
     * The first {@code lines} lines of the answer, line breaks included — what a cut that still shows
     * {@code lines + 1} lines must keep verbatim. Only the last shown line may be cut mid-line.
     */
    private static String leadingLines(String answer, int lines) {
        var all = answer.split("\n", -1);
        var kept = new StringBuilder();
        for (int i = 0; i < Math.min(lines, all.length); i++) kept.append(all[i]).append('\n');
        return kept.toString();
    }
}
