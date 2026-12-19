package org.sterl.llmpeon.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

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
 * R-UI4 adds the list look: every answer button fills its row, so all edit heads end at one right
 * edge and consecutive buttons stay close together.
 *
 * The height cap of the answer area is covered as well: a measured budget of {@code 0} collapses it
 * while the input row stays, an unmeasured one ({@code -1}) leaves the 40% fraction in charge, and a
 * purely vertical shrink lowers it.
 *
 * <p>The answer buttons are looked up by their position inside the answer row, never by tooltip —
 * the answer tooltip is itself part of the contract under test. The two action heads of the input
 * row carry no text at all (R-UI5: flat icon buttons), so they are found through the widget's own
 * tooltip constants. Programmatic {@code notifyListeners}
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

    /** One word: its own preferred button width is far below a row — the R-UI4 discriminator. */
    private static final String SHORT_ANSWER = "Kurze";
    /** Three answers no usable width fits, each with a distinct leading word so a cut row stays
     *  identifiable by its own text. */
    private static final String LONG_ALPHA = "alpha " + "The quick brown fox jumps over the lazy dog. ".repeat(6);
    private static final String LONG_BRAVO = "bravo " + "The quick brown fox jumps over the lazy dog. ".repeat(6);
    private static final String LONG_CHARLIE = "charlie " + "The quick brown fox jumps over the lazy dog. ".repeat(6);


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

    // R-UI3
    @Test
    public void answerAreaCollapsesWhenFitIsZero() {
        var submitted = new ArrayList<String>();
        var answers = twelveAnswers();

        // GIVEN the view measured its answer budget as 0 px — window too small for chrome + reserve
        var fixture = ui(() -> showQuestion(answers, submitted::add, () -> {}, () -> 0));
        try {
            assertViewHeight(fixture, 500);
            int needed = ui(() -> scroller(fixture.widget()).getMinHeight());
            int hint = ui(() -> heightHint(fixture.widget()));

            // THEN the answer area collapses instead of claiming 40% of the view (R-UI3)
            assertTrue("fixture: the answers must need more than the 40% cap, got " + needed, needed > 200);
            assertEquals("a measured budget of 0 must collapse the answer area, not apply the 40% cap",
                    0, hint);
            // AND the input row stays in place — text field + Answer/Cancel remain usable (R-UI3)
            ui(() -> {
                var input = inputRow(fixture.widget());
                assertFalse("the collapse must not dispose the input row", input.isDisposed());
                assertNotNull("the text field must stay in the input row", find(input, StyledText.class));
                assertNotNull("the Answer button must stay in the input row",
                        buttonWithTooltip(input, UserQuestionResponseWidget.TOOLTIP_SEND));
                assertNotNull("the Cancel button must stay in the input row",
                        buttonWithTooltip(input, UserQuestionResponseWidget.TOOLTIP_CANCEL));
                return null;
            });
            assertTrue("collapsing the answer area must not submit anything", submitted.isEmpty());
        } finally {
            ui(() -> dispose(fixture));
        }
    }

    // R-UI3
    @Test
    public void answerAreaCapsAtFortyPercentWhenFitUnknown() {
        var submitted = new ArrayList<String>();
        var answers = twelveAnswers();

        // GIVEN the view could not measure its chrome yet — the sentinel for "not measured"
        var fixture = ui(() -> showQuestion(answers, submitted::add, () -> {}, () -> -1));
        try {
            assertViewHeight(fixture, 500);
            int needed = ui(() -> scroller(fixture.widget()).getMinHeight());
            int hint = ui(() -> heightHint(fixture.widget()));

            // THEN the 40% fraction caps the answers on its own: inside (0, 40% of 500 px]
            assertTrue("fixture: the answers must need more than the cap, got " + needed, needed > 200);
            assertTrue("an unmeasured fit budget must leave it at the 40% cap, got " + hint,
                    hint > 0 && hint <= 200);
        } finally {
            ui(() -> dispose(fixture));
        }
    }

    // R-UI3
    @Test
    public void verticalShrinkLowersTheAnswerCap() {
        var submitted = new ArrayList<String>();
        var answers = twelveAnswers();

        // GIVEN a generous fit budget, so the 40% fraction is what caps the answers at 500 px
        var fixture = ui(() -> showQuestion(answers, submitted::add, () -> {}, () -> 100_000));
        try {
            assertViewHeight(fixture, 500);
            int first = ui(() -> heightHint(fixture.widget()));
            assertTrue("fixture: the cap must be active at 500 px height, got " + first, first > 0);

            // WHEN the window shrinks vertically only — the widget's own width and bounds stay
            ui(() -> {
                fixture.gp().setSize(600, 300);
                fixture.gp().notifyListeners(SWT.Resize, new Event());
                return null;
            });
            int second = ui(() -> heightHint(fixture.widget()));

            // THEN the cap follows the new view height instead of keeping the grown answer area
            assertViewHeight(fixture, 300);
            assertTrue("a vertical shrink must lower the answer cap: " + first + " -> " + second,
                    second < first);
            assertTrue("the cap must stay under 40% of the new 300 px height, got " + second, second <= 120);
        } finally {
            ui(() -> dispose(fixture));
        }
    }

    // R-UI2
    @Test
    public void editIconStaysInsideTheVisibleAnswerAreaForLongAnswers() {
        var longAnswer = "The quick brown fox jumps over the lazy dog. ".repeat(10);

        // GIVEN one long answer per row, at view widths from narrower than a chat column to wide
        for (int width : new int[] { 260, 300, 360, 500 }) {
            var fixture = ui(() -> showQuestion(List.of(longAnswer, "yes"), a -> { }, () -> { }));
            try {
                ui(() -> resizeAndAssertEditVisible(fixture, width, longAnswer));
            } finally {
                ui(() -> dispose(fixture));
            }
        }

        // AND with a vertical scrollbar in play: twelve long answers exceed every height cap, so the
        // bar shows and covers the right edge on cocoa — the icon must not end up under it
        var many = IntStream.rangeClosed(1, 12).mapToObj(i -> longAnswer + ' ' + i).toList();
        var scrolled = ui(() -> showQuestion(many, a -> { }, () -> { }));
        try {
            ui(() -> resizeAndAssertEditVisible(scrolled, 260, longAnswer + " 1"));
        } finally {
            ui(() -> dispose(scrolled));
        }
    }

    // R-UI4
    @Test
    public void answerButtonsFillTheirRowAndEndAtOneRightEdge() {
        var submitted = new ArrayList<String>();
        var answers = List.of(SHORT_ANSWER, LONG_ALPHA, LONG_BRAVO, LONG_CHARLIE);

        // GIVEN four answers, one of them clearly shorter than the others
        var fixture = ui(() -> showQuestion(answers, submitted::add, () -> { }));
        try {
            ui(() -> {
                var rows = answerRows(fixture.widget(), answers);
                var shortRow = rowOf(rows, SHORT_ANSWER);

                // fixture: the short answer would fit far narrower than its row — without that gap
                // "all equally wide" would already be green before R-UI4
                int naturalShort = shortRow.answerButton().computeSize(SWT.DEFAULT, SWT.DEFAULT).x;
                int longWidth = rowOf(rows, LONG_ALPHA).answerButton().getBounds().width;
                assertTrue("fixture: '" + SHORT_ANSWER + "' must prefer far less than the long rows take, "
                        + "natural " + naturalShort + " px vs. " + longWidth + " px — " + widthReport(rows),
                        naturalShort + 50 < longWidth);

                // THEN all answer buttons are equally wide — the short one fills its row as well
                for (var row : rows) {
                    assertEquals("R-UI4: every answer button must fill its row, " + SHORT_ANSWER
                            + " included — " + widthReport(rows), longWidth,
                            row.answerButton().getBounds().width);
                }

                // AND the edit heads form one edge: all end at the same distance to the right
                for (var row : rows) {
                    assertEquals("R-UI4: every edit head must end at the same right edge — "
                            + edgeReport(rows), editRightEdge(shortRow), editRightEdge(row));
                }

                // AND two answer buttons sit clearly closer than one row height
                for (var i = 1; i < rows.size(); i++) {
                    var above = rows.get(i - 1);
                    var below = rows.get(i);
                    assertTrue("R-UI4: at most 8 px between the answer buttons of '"
                            + shorten(above.answer()) + "' and '" + shorten(below.answer()) + "', got "
                            + gapBetween(above, below) + " px", gapBetween(above, below) <= 8);
                }

                // AND the short answer keeps its own text, left-aligned — a filled row, not filled text
                assertEquals("a short answer must not be padded out", SHORT_ANSWER,
                        shortRow.answerButton().getText());
                assertTrue("the short answer's text must stay left-aligned in its row",
                        (shortRow.answerButton().getStyle() & SWT.LEFT) != 0);
                assertTrue("building the widget must not submit anything", submitted.isEmpty());
                return null;
            });
        } finally {
            ui(() -> dispose(fixture));
        }
    }


    /**
     * UI-thread only (call inside {@code ui(...)}). Shrinks the view to {@code width} and asserts that
     * the edit icon of the first answer row lies completely inside the answer area the user sees. The
     * answer must also really have been cut — an answer that fits its button puts nothing at risk and
     * would make the assertion worthless.
     */
    private Object resizeAndAssertEditVisible(Fixture fixture, int width, String fullAnswer) {
        fixture.gp().setSize(width, 500);
        fixture.gp().layout(true, true);
        fixture.gp().notifyListeners(SWT.Resize, new Event());
        var w = fixture.widget();
        var sc = scroller(w);
        var answer = answerButton(w, 0);
        var edit = editButton(w, 0);
        int visible = visibleAnswerWidth(sc);
        int editRight = row(w, 0).getLocation().x + edit.getBounds().x + edit.getBounds().width;
        var shown = answer.getText();
        assertTrue("fixture at " + width + " px: the answer must be cut to a prefix plus ellipsis, "
                + "otherwise nothing is at risk — got '" + shown + "'",
                shown.endsWith("…") && shown.length() < fullAnswer.length()
                        && fullAnswer.startsWith(shown.substring(0, shown.length() - 1)));
        assertTrue("the edit icon must be fully visible at " + width + " px view width: it ends at "
                + editRight + " px while the visible answer area is " + visible + " px wide (scroller "
                + sc.getBounds().width + " px, client " + sc.getClientArea().width + " px, answer button "
                + answer.getBounds().width + " px, vBar "
                + (sc.getVerticalBar() == null ? "none"
                        : sc.getVerticalBar().getSize().x + " visible=" + sc.getVerticalBar().getVisible())
                + ")",
                editRight <= visible);
        return null;
    }

    /**
     * UI-thread only. What the user sees of the answer area: the scroller's client area, minus a
     * vertical bar that is painted over the content instead of taking space from it.
     */
    private static int visibleAnswerWidth(ScrolledComposite sc) {
        int width = sc.getClientArea().width;
        var bar = sc.getVerticalBar();
        if (bar != null && bar.getVisible() && bar.getSize().x > 0 && sc.getBounds().width == width) {
            width -= bar.getSize().x;
        }
        return width;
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
        return showQuestion(answers, onAnswer, onSubmitDone, null);
    }

    /**
     * UI-thread only (call inside {@code ui(...)}), as above, with the view's fit budget
     * ({@code -1} = not measured, {@code 0} = no space) wired in before the first show.
     */
    private Fixture showQuestion(List<String> answers, Consumer<String> onAnswer, Runnable onSubmitDone,
            IntSupplier maxHeightSource) {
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
        if (maxHeightSource != null) widget.setMaxHeightSupplier(maxHeightSource);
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
        return find(parent, type, any -> true);
    }

    /** UI-thread only. Depth-first lookup of the first control of {@code type} that {@code accept} takes. */
    private static <T> T find(Composite parent, Class<T> type, Predicate<T> accept) {
        for (Control child : parent.getChildren()) {
            if (type.isInstance(child) && accept.test(type.cast(child))) return type.cast(child);
            if (child instanceof Composite nested) {
                T found = find(nested, type, accept);
                if (found != null) return found;
            }
        }
        return null;
    }

    /** UI-thread only. The scroller's layout cap — what the layout manager actually honours (R-UI3). */
    private static int heightHint(UserQuestionResponseWidget widget) {
        return ((GridData) scroller(widget).getLayoutData()).heightHint;
    }

    /**
     * UI-thread only (call inside {@code ui(...)}). Cap assertions are worthless on a fixture the
     * layout never measured, so every cap test pins the view height it assumes before it reads a hint.
     */
    private static void assertViewHeight(Fixture fixture, int expected) {
        int measured = fixture.gp().getClientArea().height;
        assertEquals("fixture: the view composite must be measured at " + expected + " px, got " + measured,
                expected, measured);
    }

    /** Twelve three-line answers: their content height exceeds every cap these tests use. */
    private static List<String> twelveAnswers() {
        return IntStream.rangeClosed(1, 12).mapToObj(i -> "answer " + i + "\nbravo\ncharlie").toList();
    }

    /** UI-thread only. The widget's non-scrolling child: text field + Answer/Cancel (R-UI3). */
    private static Composite inputRow(UserQuestionResponseWidget widget) {
        for (Control child : widget.getChildren()) {
            if (child instanceof Composite composite && !(child instanceof ScrolledComposite)) {
                return composite;
            }
        }
        throw new AssertionError("no input row in " + widget);
    }

    /**
     * UI-thread only. The action heads are flat icon buttons — their tooltip is their only label,
     * so it is the lookup key. Taken from the widget's constants, never copied here.
     */
    private static Button buttonWithTooltip(Composite parent, String tooltip) {
        return find(parent, Button.class, button -> tooltip.equals(button.getToolTipText()));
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

    /**
     * One answer row with its two buttons, resolved on the UI thread. {@code answer} is the FULL
     * answer the row stands for, so a failure can name it.
     */
    private record AnswerRow(String answer, Composite row, Button answerButton, Button editButton) {}

    /**
     * UI-thread only (call inside {@code ui(...)}). Every answer row in widget order, each matched to
     * the full answer it shows. Row roles come from the control's own shape — the answer button
     * carries the text, the edit button the icon — so nothing pins a child index or a child count and
     * an extra control in a row cannot silently swap the two.
     */
    private static List<AnswerRow> answerRows(UserQuestionResponseWidget widget, List<String> answers) {
        var content = (Composite) scroller(widget).getContent();
        var rows = new ArrayList<AnswerRow>();
        for (Control child : content.getChildren()) {
            if (!(child instanceof Composite row)) continue;
            var button = find(row, Button.class, b -> !b.getText().isEmpty() && b.getImage() == null);
            if (button == null) continue;
            var matched = answers.stream().filter(a -> shows(button.getText(), a)).toList();
            if (matched.size() != 1) {
                throw new AssertionError("row shows '" + button.getText() + "' — matches " + matched.size()
                        + " fixture answers, need exactly 1 to tell the rows apart");
            }
            var edit = find(row, Button.class, b -> b.getImage() != null);
            if (edit == null) throw new AssertionError("row of '" + matched.get(0) + "' has no edit icon");
            rows.add(new AnswerRow(matched.get(0), row, button, edit));
        }
        if (rows.size() != answers.size()) {
            throw new AssertionError("fixture needs " + answers.size() + " answer rows, the widget built "
                    + rows.size() + " (" + widthReport(rows) + ")");
        }
        return rows;
    }

    /** Whether {@code buttonText} is the answer whole, or a cut prefix of it plus the ellipsis. */
    private static boolean shows(String buttonText, String answer) {
        var shown = buttonText.endsWith("…") ? buttonText.substring(0, buttonText.length() - 1) : buttonText;
        return !shown.isEmpty() && answer.startsWith(shown);
    }

    /** UI-thread only. */
    private static AnswerRow rowOf(List<AnswerRow> rows, String answer) {
        return rows.stream().filter(r -> r.answer().equals(answer)).findFirst()
                .orElseThrow(() -> new AssertionError("no row matched '" + answer + "' — " + widthReport(rows)));
    }

    /** UI-thread only. Right edge of a row's edit head, in the answer area's coordinates. */
    private static int editRightEdge(AnswerRow row) {
        var edit = row.editButton().getBounds();
        return row.row().getLocation().x + edit.x + edit.width;
    }

    /** UI-thread only. White distance between the answer-button rectangles of two consecutive rows. */
    private static int gapBetween(AnswerRow above, AnswerRow below) {
        return top(below) - bottom(above);
    }

    private static int top(AnswerRow row) {
        return row.row().getLocation().y + row.answerButton().getBounds().y;
    }

    private static int bottom(AnswerRow row) {
        return top(row) + row.answerButton().getBounds().height;
    }

    /** Each row's answer with its button width — a width failure has to name the short answer. */
    private static String widthReport(List<AnswerRow> rows) {
        return rows.stream().map(r -> "'" + shorten(r.answer()) + "'=" + r.answerButton().getBounds().width
                + "px").collect(Collectors.joining(", "));
    }

    /** UI-thread only. Each row's answer with the right edge of its edit head. */
    private static String edgeReport(List<AnswerRow> rows) {
        return rows.stream().map(r -> "'" + shorten(r.answer()) + "'→" + editRightEdge(r) + "px")
                .collect(Collectors.joining(", "));
    }

    /** First line of an answer, short enough to keep a failure message readable. */
    private static String shorten(String answer) {
        var first = answer.lines().findFirst().orElse("");
        return first.length() <= 24 ? first : first.substring(0, 24) + "…";
    }

}
