package org.sterl.llmpeon.parts.widget;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

import org.eclipse.debug.ui.DebugUITools;
import org.eclipse.debug.ui.IDebugUIConstants;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.events.ControlAdapter;
import org.eclipse.swt.events.ControlEvent;
import org.eclipse.swt.events.KeyListener;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.layout.RowData;
import org.eclipse.swt.layout.RowLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.ScrollBar;
import org.sterl.llmpeon.parts.AIChatView;
import org.sterl.llmpeon.parts.shared.EclipseUiUtil;
import org.sterl.llmpeon.parts.shared.ImageUtil;
import org.sterl.llmpeon.parts.shared.SwtUtil;
import org.sterl.llmpeon.parts.tools.AskUserTool;

/**
 * Inline question widget shown in place of {@link UserInputWidget} while the LLM is waiting
 * for a user answer - the question itself is rendered as a chat message by
 * {@link AIChatView}. Predefined answers are rendered as push buttons
 * (a click submits that answer immediately; the edit button copies the full answer into the
 * text field), plus an auto-growing text field for a free-form answer; the Go button (or
 * Ctrl/Cmd+Enter) always submits the trimmed {@link TextInputWidget#getText()}.
 *
 * <p>Answer button texts are capped at {@value #MAX_ANSWER_LINES} lines (line breaks preserved,
 * ellipsis truncation); the full answer stays available via the edit button and via the
 * tooltip while the text is truncated.
 */
public class UserQuestionResponseWidget extends Composite {

    /** Go-button tooltip — the button submits the text field as the answer. */
    public static final String TOOLTIP_SEND = "Send answer (Ctrl+Enter)";
    /**
     * Stop-button tooltip — the button answers the open question with {@link #CANCEL}, which
     * ends the running turn (the tool reports a cancellation instead of a result the model
     * could talk on). Naming anything else would promise a behaviour the button does not have.
     */
    public static final String TOOLTIP_CANCEL = "Cancel question — stops the current run";

    public static final String CANCEL = AskUserTool.CANCEL;
    private static final int MAX_ANSWER_LINES = 3;
    /** What an answer row keeps clear beside its two buttons: its GridLayout margins plus
     *  horizontalSpacing, plus the insets the container's RowLayout takes on cocoa — measured
     *  5+5+0+3+3 = 16 px (R-UI4 took horizontalSpacing from 3 to 0) — and deliberately left at 24:
     *  the 8 px surplus over that sum is what keeps the edit head out from under the vertical bar,
     *  guarded by
     *  {@code UserQuestionResponseWidgetTest#editIconStaysInsideTheVisibleAnswerAreaForLongAnswers}. */
    private static final int ROW_ALLOWANCE_PX = 24;
    /** A native PUSH button is wider than its text — cocoa measures ~39 px of bezel. The text budget
     *  has to stay clear of it: text that fits the row but not the bezel is clipped by the button
     *  itself, and then the widget's own truncation (and with it the tooltip) never happened. */
    private static final int BUTTON_BEZEL_PX = 40;
    /** Floor of the text budget: a very narrow view still shows a few glyphs instead of nothing. */
    private static final int MIN_TEXT_PX = 40;
    private static final double CAP_FRACTION = 0.4;
    /** Widget chrome between the widget's top edge and the answer area's bottom edge:
     *  marginHeight*2 + verticalSpacing (4+4+4) - everything but the input row itself. */
    private static final int LAYOUT_CHROME_PX = 12;
    private ScrolledComposite answersScroller;
    private GridData answersScrollerData;
    private Composite capWatchSource;
    private ControlAdapter capWatchListener;
    private IntSupplier maxHeightSupplier;
    private Composite answersContainer;
    private Composite inputRow;
    /** Edit icon shared by all answer rows; loaded on first use, owned (disposed) by this widget. */
    private Image editIcon;
    /** Answer button and its edit button, index-aligned — both are created per row in showQuestion. */
    private final List<Button> answerButtons = new ArrayList<>();
    private final List<Button> editButtons = new ArrayList<>();
    private final List<String> answerTexts = new ArrayList<>();
    private final TextInputWidget textInput;
    private final Runnable onSubmitDone;

    private final AtomicReference<Consumer<String>> pendingAnswer = new AtomicReference<>();

    public UserQuestionResponseWidget(Composite parent, int style, Runnable onSubmitDone) {
        super(parent, style);
        this.onSubmitDone = onSubmitDone;

        GridLayout layout = new GridLayout(1, false);
        layout.marginWidth = 4;
        layout.marginHeight = 4;
        layout.verticalSpacing = 4;
        setLayout(layout);

        addControlListener(new ControlAdapter() {
            @Override
            public void controlResized(ControlEvent e) {
                applyAnswerLayout();
            }
        });

        // Capped, vertically scrollable answer area (R-UI3); no layout on the scroller.
        answersScroller = new ScrolledComposite(this, SWT.V_SCROLL);
        answersScrollerData = new GridData(SWT.FILL, SWT.TOP, true, false);
        answersScroller.setLayoutData(answersScrollerData);
        answersScroller.setExpandHorizontal(true);
        answersScroller.setExpandVertical(true);

        // answersContainer placeholder - rebuilt on each showQuestion() call
        answersContainer = new Composite(answersScroller, SWT.NONE);
        RowLayout answersLayout = new RowLayout(SWT.VERTICAL);
        answersLayout.spacing = 1; // R-UI4: rows sit close together, see the row GridLayout below
        answersContainer.setLayout(answersLayout);
        answersScroller.setContent(answersContainer);

        // Bottom row: text input (left) + button column (right)
        inputRow = new Composite(this, SWT.NONE);
        GridLayout inputRowLayout = new GridLayout(2, false);
        inputRowLayout.marginWidth = 2;
        inputRowLayout.marginHeight = 2;
        inputRowLayout.horizontalSpacing = 0;
        inputRow.setLayout(inputRowLayout);
        inputRow.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, false));

        textInput = new TextInputWidget(inputRow, SWT.NONE, 2, 7, this::requestReflow);
        textInput.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, false));
        textInput.setData(WidgetCss.CSS_CLASS_NAME_KEY, EclipseUiUtil.CSS_CLASS_USER_QUESTION_RESPONSE_WIDGET);

        // Ctrl/Cmd+Enter submits
        textInput.addKeyListener(KeyListener.keyPressedAdapter(e -> {
            if (e.keyCode == SWT.CR || e.keyCode == SWT.LF) {
                boolean send = (e.stateMask & SWT.CTRL) != 0 || (e.stateMask & SWT.COMMAND) != 0;
                if (send) {
                    e.doit = false;
                    doSubmit();
                }
            }
        }));

        // Right action column — the chat input's column rebuilt with its own layout values
        // (R-UI5): filler (expand), Stop, Go, no mic. Recording would mean turn text here, not
        // an answer, so the mic head has no meaning in a question.
        Composite rightColumn = new Composite(inputRow, SWT.NONE);
        GridLayout rcLayout = new GridLayout(1, false);
        rcLayout.marginWidth = 0;
        rcLayout.marginHeight = 0;
        rcLayout.verticalSpacing = 0;
        rightColumn.setLayout(rcLayout);
        rightColumn.setLayoutData(new GridData(SWT.CENTER, SWT.FILL, false, true));
        rightColumn.setBackgroundMode(SWT.INHERIT_DEFAULT);
        rightColumn.setData(WidgetCss.CSS_CLASS_NAME_KEY, EclipseUiUtil.CSS_CLASS_USER_QUESTION_RESPONSE_WIDGET);

        Label filler = new Label(rightColumn, SWT.NONE);
        GridData fillerData = new GridData(SWT.FILL, SWT.FILL, false, true);
        fillerData.heightHint = 0;
        filler.setLayoutData(fillerData);
        filler.setData(WidgetCss.CSS_CLASS_NAME_KEY, EclipseUiUtil.CSS_CLASS_USER_QUESTION_RESPONSE_WIDGET);

        Button stopButton = SwtUtil.createIconButton(rightColumn, ImageUtil.loadImage(this, ImageUtil.STOP),
                TOOLTIP_CANCEL);
        stopButton.setLayoutData(new GridData(SWT.CENTER, SWT.FILL, false, false));
        stopButton.addListener(SWT.Selection, e -> cancel());

        // shared image registry — must NOT be disposed with the widget
        Button goButton = SwtUtil.createIconButton(rightColumn,
                DebugUITools.getImage(IDebugUIConstants.IMG_ACT_RUN), TOOLTIP_SEND);
        goButton.setLayoutData(new GridData(SWT.CENTER, SWT.BOTTOM, false, false));
        goButton.addListener(SWT.Selection, e -> doSubmit());
    }

    private void requestReflow() {
        layout(true, true);
        Composite p = getParent();
        if (p == null) return;
        p.layout(new Control[]{ this });
        Composite pp = p.getParent();
        if (pp != null) pp.layout(new Control[]{ p });
    }

    private void doSubmit() {
        String answer = textInput.getText().trim();
        submitAnswer(answer.isEmpty() ? CANCEL : answer);
    }

    private void submitAnswer(String answer) {
        Consumer<String> callback = pendingAnswer.getAndSet(null);
        if (callback != null) {
            onSubmitDone.run();
            callback.accept(answer);
        }
    }

    // -------------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------------

    /**
     * R-UI3: sets the source for the fit-based answer-area limit - the height the widget may
     * occupy so the view's fixed chrome stays visible and the input row never gets cut off.
     * The supplier is evaluated on every layout pass and must not throw; it follows the sentinel
     * protocol of {@code AIChatView#answerAreaFitHeight()}: {@code -1} = not measured, apply the 40%
     * cap alone, every value {@code >= 0} = a real budget, {@code 0} collapsing the answer area.
     * Optional; may be set once before the first {@link #showQuestion}.
     */
    public void setMaxHeightSupplier(IntSupplier maxHeightSupplier) {
        this.maxHeightSupplier = maxHeightSupplier;
    }

    /**
     * Populates and reveals the widget. Must be called on the UI thread.
     */
    public void showQuestion(List<String> answers, Consumer<String> onAnswer) {
        pendingAnswer.set(onAnswer);
        watchGrandparentResize();

        for (Control c : answersContainer.getChildren()) c.dispose();
        answerButtons.clear();
        editButtons.clear();
        answerTexts.clear();
        for (String answer : answers) {
            Composite row = new Composite(answersContainer, SWT.NONE);
            // R-UI4: tight rows — the answers read as one list, not as a stack of boxes, and the
            // head sits directly beside its edit head.
            GridLayout rowLayout = new GridLayout(2, false);
            rowLayout.marginHeight = 2;
            rowLayout.horizontalSpacing = 0;
            row.setLayout(rowLayout);
            row.setLayoutData(new RowData(SWT.DEFAULT, SWT.DEFAULT));
            row.setBackgroundMode(SWT.INHERIT_DEFAULT);
            row.setData(WidgetCss.CSS_CLASS_NAME_KEY, EclipseUiUtil.CSS_CLASS_USER_QUESTION_RESPONSE_WIDGET);

            Button answerButton = new Button(row, SWT.PUSH | SWT.LEFT);
            // R-UI4: vertical FILL pairs the two heads — the edit head fills the answer button's row
            // height instead of floating in it at its own 27 px.
            // The 33 px hint is what makes that pairing visible on cocoa: a PUSH button without an
            // explicit font gets the rigid NSBezelStylePush at height <= 32 and only the flexible
            // bezel above it, while the edit head always gets the flexible one because setImage()
            // sets a font. Equal 32 px bounds then still draw two different boxes (measured 23 pt
            // against 28 pt, 8 pt of white between them). One px over that threshold — a cocoa
            // private, so a platform/behaviour change here shows up as two boxes again, not as an error.
            var answerData = new GridData(SWT.BEGINNING, SWT.FILL, false, true);
            answerData.heightHint = 33;
            answerButton.setLayoutData(answerData);
            answerButton.addListener(SWT.Selection, e -> submitAnswer(answer));
            answerButtons.add(answerButton);
            answerTexts.add(answer);

            Button editButton = new Button(row, SWT.PUSH);
            editButton.setLayoutData(new GridData(SWT.CENTER, SWT.FILL, false, true));
            editButtons.add(editButton);
            if (editIcon == null) editIcon = ImageUtil.loadImage(this, ImageUtil.Icon.EDIT);
            editButton.setImage(editIcon);
            editButton.setToolTipText("Edit answer");
            editButton.addListener(SWT.Selection, e -> {
                textInput.setText(answer);
                textInput.setFocus();
                textInput.setCaretOffset(answer.length());
            });
        }

        textInput.clearText();
        applyAnswerLayout();
        requestReflow();
        textInput.setFocus();
    }

    /**
     * Truncation with ellipsis, capped at maxLines lines: line breaks are preserved, every
     * line must fit maxWidth; longer answers are cut with an ellipsis. The full answer
     * stays available via the edit button and via the tooltip while the text is truncated.
     */
    private static String truncate(String text, Button button, int maxWidth, int maxLines) {
        if (text == null) return "";
        GC gc = new GC(button);
        try {
            gc.setFont(button.getFont());
            if (fits(gc, text, maxWidth, maxLines)) return text;
            // binary search over code points: a cut must never split a surrogate pair (emoji)
            int lo = 0;
            int hi = text.codePointCount(0, text.length());
            while (lo < hi) {
                int mid = (lo + hi + 1) / 2;
                if (fits(gc, prefix(text, mid) + "\u2026", maxWidth, maxLines)) {
                    lo = mid;
                } else {
                    hi = mid - 1;
                }
            }
            return prefix(text, lo) + "\u2026";
        } finally {
            gc.dispose();
        }
    }

    /** The first {@code codePoints} code points of text. */
    private static String prefix(String text, int codePoints) {
        return text.substring(0, text.offsetByCodePoints(0, codePoints));
    }

    /**
     * true if s occupies at most maxLines lines (line breaks via \n stay) and no line is
     * wider than maxWidth. Only stringExtent().x is measured per split line: on GTK
     * stringExtent is single-paragraph, so .y never reflects \n.
     */
    private static boolean fits(GC gc, String s, int maxWidth, int maxLines) {
        String[] lines = s.split("\n", -1);
        if (lines.length > maxLines) return false;
        for (String line : lines) {
            if (gc.stringExtent(line).x > maxWidth) return false;
        }
        return true;
    }

    /**
     * Re-truncates every answer button (max {@value #MAX_ANSWER_LINES} lines) to the width its row
     * really gets inside the scroller's viewport, so the cap follows window/monitor resizes, and caps
     * the button itself so no row can grow past that viewport — the answer area has no horizontal
     * scrollbar, so an over-wide row cuts the edit icon off instead of making it scrollable.
     * Then sizes the answer area: the scroller's minSize is the full
     * content height (SWT uses it only as a floor - {@code ScrolledCompositeLayout.computeSize}
     * does {@code max(size.y, minHeight)} - and it is what makes {@code needVScroll} show the
     * scrollbar when content exceeds the visible height), while the real cap comes from the
     * scroller's {@code GridData.heightHint} (R-UI3: scrollbar only when needed).
     */
    private void applyAnswerLayout() {
        int viewport = answerViewportWidth();
        for (int i = 0; i < answerButtons.size(); i++) {
            Button button = answerButtons.get(i);
            Button edit = editButtons.get(i);
            if (button.isDisposed() || edit.isDisposed()) continue;
            int allowance = Math.max(0, viewport - edit.computeSize(SWT.DEFAULT, SWT.DEFAULT).x
                    - ROW_ALLOWANCE_PX);
            String full = answerTexts.get(i);
            String truncated = truncate(full, button, Math.max(MIN_TEXT_PX, allowance - BUTTON_BEZEL_PX),
                    MAX_ANSWER_LINES);
            button.setText(truncated);
            button.setToolTipText(truncated.equals(full) ? null : full);
            fillAnswerWidth(button, allowance);
        }
        answersContainer.layout(true, true);
        Point cs = answersContainer.computeSize(SWT.DEFAULT, SWT.DEFAULT);
        answersScroller.setMinSize(0, cs.y);
        int newHeightHint = Math.min(cs.y, capHeight());
        if (answersScrollerData.heightHint != newHeightHint) {
            // A changed heightHint only takes effect on a layout pass of the parent
            // chain; without one (e.g. after the last resize event) the old size sticks.
            // The change guard stops the loop: a second pass sees the hint unchanged.
            answersScrollerData.heightHint = newHeightHint;
            answersScroller.setLayoutData(answersScrollerData);
            requestReflow();
        }
        answersScroller.layout(true, true);
    }

    /**
     * The width an answer row really gets. The scroller's client area is the reference, not the
     * widget's own width: the row lives inside the scroller. Where the platform paints the vertical
     * bar <em>over</em> the content (cocoa keeps clientArea == scroller width while the bar is
     * visible) the bar covers the right edge, so its width comes off too — otherwise the edit icon
     * sits under the scrollbar. Before the first layout the scroller has no width; then the widget's
     * own client area is the only signal, and the next resize corrects it.
     */
    private int answerViewportWidth() {
        int width = answersScroller.getClientArea().width;
        if (width <= 0) return Math.max(0, getClientArea().width - 8);
        ScrollBar bar = answersScroller.getVerticalBar();
        if (bar != null && bar.getVisible() && bar.getSize().x > 0
                && answersScroller.getBounds().width == width) {
            width -= bar.getSize().x;
        }
        return Math.max(0, width);
    }

    /**
     * Stretches the answer button to {@code allowance} px — the full row (R-UI4). Equal widths are
     * what put every edit head at the same distance to the right edge; left to itself GridLayout
     * sizes each button to its own text plus bezel, which is what made the edit column ragged. The
     * button keeps {@code SWT.LEFT}, so a short answer's text stays at the left of the widened button.
     */
    private static void fillAnswerWidth(Button button, int allowance) {
        if (!(button.getLayoutData() instanceof GridData data)) return;
        if (data.widthHint != allowance) {
            data.widthHint = allowance;
            button.setLayoutData(data);
        }
    }

    /**
     * Height cap for the answer area (R-UI3), applied as the scroller's {@code GridData.heightHint}
     * (the only mechanism that actually caps: ScrolledComposite minSize is a floor, not a max).
     * Cap = min(fit-based limit, 40% of the grandparent's client height), never below 0.
     * The fit limit (from {@link #setMaxHeightSupplier}) is what keeps the input row visible
     * on small windows: when the space is too small the answer area collapses (0 px) and the
     * text field + Answer/Cancel stay usable; the answers come back on enlarging the window.
     * Only an unmeasured fit limit ({@code -1}) lets the 40% fraction apply alone — a measured
     * budget of {@code 0} collapses the area instead. A widget that is not yet measured (no
     * grandparent size) gets 0; the next resize event corrects it.
     */
    private int capHeight() {
        if (isDisposed()) return 0;
        Composite parent = getParent();
        Composite gp = parent != null && !parent.isDisposed() ? parent.getParent() : null;
        if (gp == null || gp.isDisposed()) return 0;
        int avail = gp.getClientArea().height;
        if (avail <= 0) return 0;
        int gpCap = (int) (avail * CAP_FRACTION);
        int fit = fitLimit();
        if (fit < 0) return gpCap;
        int ownFixed = (inputRow != null && !inputRow.isDisposed() ? inputRow.getSize().y : 0)
                + LAYOUT_CHROME_PX;
        return Math.max(0, Math.min(gpCap, fit - ownFixed));
    }

    /**
     * The view's fit budget, passed through uninterpreted. Only {@code -1} means "not measured"
     * (see {@code AIChatView#answerAreaFitHeight()}) and leaves the 40% cap alone; {@code 0} is a hard
     * limit — measured, no space — and collapses the answer area.
     */
    private int fitLimit() {
        return maxHeightSupplier == null ? -1 : maxHeightSupplier.getAsInt();
    }

    /**
     * R-UI3: a purely vertical window shrink does not change this widget's bounds (its
     * height follows the old heightHint, the width stays), so the widget's own
     * {@code controlResized} never fires. The grandparent (the whole view) is resized on
     * every window resize and is the only reference whose size changes reliably - watch it
     * once, lazily on first show.
     */
    private void watchGrandparentResize() {
        if (capWatchSource != null) return;
        Composite parent = getParent();
        Composite gp = parent != null && !parent.isDisposed() ? parent.getParent() : null;
        if (gp == null || gp.isDisposed()) return;
        capWatchListener = new ControlAdapter() {
            @Override
            public void controlResized(ControlEvent e) {
                if (isDisposed() || gp.isDisposed()) return;
                applyAnswerLayout();
            }
        };
        capWatchSource = gp;
        gp.addControlListener(capWatchListener);
    }

    @Override
    public void dispose() {
        if (capWatchSource != null && !capWatchSource.isDisposed()) {
            capWatchSource.removeControlListener(capWatchListener);
        }
        capWatchSource = null;
        super.dispose();
    }

    /**
     * Resets the widget without firing the answer callback. Must be called on the UI thread.
     */
    public void hideQuestion() {
        pendingAnswer.set(null);
        textInput.clearText();
        for (Control c : answersContainer.getChildren()) c.dispose();
        answerButtons.clear();
        editButtons.clear();
        answerTexts.clear();
        answersContainer.layout(true, true);
        if (!answersScroller.isDisposed()) {
            answersScrollerData.heightHint = SWT.DEFAULT;
            answersScroller.setLayoutData(answersScrollerData);
            answersScroller.setMinSize(0, 0);
        }
    }

    /**
     * Fires the pending answer callback with {@code "[canceled]"} and resets the widget.
     * Safe to call when no question is pending (no-op).
     */
    public void cancel() {
        Consumer<String> callback = pendingAnswer.getAndSet(null);
        if (callback != null) {
            onSubmitDone.run();
            callback.accept(CANCEL);
        }
    }

    /**
     * Releases the pending answer latch with {@code "[canceled]"} without touching any SWT
     * widgets. Safe to call from {@code @PreDestroy} when widgets may already be disposed.
     */
    public void cancelSilently() {
        Consumer<String> callback = pendingAnswer.getAndSet(null);
        if (callback != null) callback.accept(CANCEL);
    }

    public boolean setFocus() {
        return textInput.setFocus();
    }
}
