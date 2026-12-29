package org.sterl.llmpeon.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.Text;
import org.junit.Test;
import org.sterl.llmpeon.parts.widget.AgentMemoryDialog;
import org.sterl.llmpeon.shared.WorkspaceGuideline;

/**
 * Tests the content seam of {@link AgentMemoryDialog} (sash-split table + selection-driven full-text
 * detail) without opening the modal dialog. Display/Shell lifecycle and UI-thread access come
 * from {@link AbstractSwtUiTest}.
 */
public class AgentMemoryDialogTest extends AbstractSwtUiTest {

    private static final WorkspaceGuideline FIRST = new WorkspaceGuideline("first rule", "2026-01-01");
    private static final WorkspaceGuideline SECOND = new WorkspaceGuideline("second rule", "2026-01-02");
    /** >100 chars so the untruncated cell and detail text are observable. */
    private static final WorkspaceGuideline LONG =
            new WorkspaceGuideline("x".repeat(150), "2026-01-03");
    private static final WorkspaceGuideline MULTILINE =
            new WorkspaceGuideline("line1\r\nline2\nline3", "2026-01-04");
    /** The trash button's tooltip — the tests find the button by it, never by a child index. */
    private static final String FORGET_TOOLTIP = "Forget this guideline";
    /** R-AMD-1: the button is labelled like the others, not a bare glyph. */
    private static final String FORGET_LABEL = "Forget";

    @Test
    public void content_showsSlotDateAndTextColumns() {
        // WHEN the content is built on a parent
        var content = content(List.of(FIRST));

        // THEN the table shows a header row with the zero-width spacer and the three real
        // columns with their widths — the spacer keeps the slot column off index 0, which
        // Win32 ignores text alignment on
        var table = table(content);
        assertTrue("the header row must be visible", ui(table::getHeaderVisible));
        var columns = ui(() -> table.getColumns());
        assertEquals(4, columns.length);
        assertEquals("", ui(() -> columns[0].getText()));
        assertEquals(0, ui(() -> columns[0].getWidth()).intValue());
        assertFalse("the spacer column must not be draggable", ui(() -> columns[0].getResizable()));
        assertEquals("#", ui(() -> columns[1].getText()));
        assertEquals("Created At", ui(() -> columns[2].getText()));
        assertEquals("Text", ui(() -> columns[3].getText()));
        assertEquals(40, ui(() -> columns[1].getWidth()).intValue());
        assertEquals(90, ui(() -> columns[2].getWidth()).intValue());
    }

    @Test
    public void columns_fitTheVisibleWidth() {
        // GIVEN enough guidelines that the real dialog needs the vertical scrollbar
        var many = new ArrayList<WorkspaceGuideline>();
        for (int i = 0; i < 60; i++) {
            many.add(new WorkspaceGuideline("rule " + i, "2026-01-01"));
        }
        var content = content(many);
        var table = table(content);
        var columns = ui(() -> table.getColumns());

        // WHEN the table gets a real size (as the dialog layout hands it)
        ui(() -> {
            table.setSize(500, 200);
            table.notifyListeners(SWT.Resize, new Event());
            return null;
        });

        // THEN the columns fit the client area exactly
        assertColumnsFitClientArea(table, columns);

        // WHEN the table is resized narrower, the fit rule still holds at any size
        ui(() -> {
            table.setSize(360, 200);
            table.notifyListeners(SWT.Resize, new Event());
            return null;
        });
        assertColumnsFitClientArea(table, columns);
    }

    /**
     * The invariant: the columns fill the client area (which already excludes the border and the
     * visible scrollbars) to within 1px of slack — enough that GTK cannot tip the total into a
     * horizontal scrollbar — and never overflow it. The Text column fills the leftover.
     */
    private void assertColumnsFitClientArea(Table table, TableColumn[] columns) {
        ui(() -> {
            int sum = 0;
            for (TableColumn column : columns) {
                sum += column.getWidth();
            }
            int clientWidth = table.getClientArea().width;
            assertTrue("the columns must not overflow the client area by even 1px (got "
                    + (sum - clientWidth) + "px — that shows a horizontal scrollbar)",
                    sum <= clientWidth);
            assertTrue("the columns must fill the client area to within 1px (got "
                    + (clientWidth - sum) + "px dead gap)",
                    sum >= clientWidth - 1);
            return null;
        });
    }

    @Test
    public void content_rendersOneRowPerGuidelineWithSlotDateAndSingleLineText() {
        // GIVEN four guidelines incl. a long and a multiline one
        var guidelines = List.of(FIRST, SECOND, LONG, MULTILINE);

        // WHEN the content is built on a parent
        var content = content(guidelines);

        // THEN every row shows its 1-based slot, the creation date and the full text
        var items = ui(() -> table(content).getItems());
        assertEquals(4, items.length);
        assertEquals("1", ui(() -> items[0].getText(1)));
        assertEquals("2026-01-01", ui(() -> items[0].getText(2)));
        assertEquals("2", ui(() -> items[1].getText(1)));
        assertEquals("2026-01-02", ui(() -> items[1].getText(2)));
        assertEquals("3", ui(() -> items[2].getText(1)));
        // THEN the long text stays untruncated in the cell (the widget clips at its own width)
        assertEquals(LONG.text(), ui(() -> items[2].getText(3)));
        assertTrue("fixture must make the untruncated text observable", LONG.text().length() > 100);

        // THEN newlines are collapsed to spaces — a table cell renders on one line
        assertEquals("4", ui(() -> items[3].getText(1)));
        assertEquals("line1 line2 line3", ui(() -> items[3].getText(3)));
        assertFalse(ui(() -> items[3].getText(3)).contains("\n"));
    }

    @Test
    public void content_splitsTableAndDetailByDraggableSash() {
        // WHEN the content is built on a parent
        var content = content(List.of(FIRST));

        // THEN the single child is a vertical SashForm (horizontal draggable divider,
        // table on top / detail below — like the divider between Eclipse views stacked vertically)
        var children = ui(() -> content.composite().getChildren());
        assertEquals(1, children.length);
        var sash = ui(() -> (SashForm) children[0]);
        assertEquals(SWT.VERTICAL, ui(() -> sash.getOrientation()).intValue());

        // THEN the sash holds the top pane (filter field + table) and the detail, weighted 2:1
        // so the table starts at ~2/3
        var sashChildren = ui(() -> sash.getChildren());
        assertEquals(2, sashChildren.length);
        var topPane = ui(() -> (Composite) sashChildren[0]);
        assertEquals("the top pane must hold the filter field and the table",
                2, ui(() -> topPane.getChildren()).length);
        assertSame(filter(content), ui(() -> topPane.getChildren()[0]));
        assertSame(table(content), ui(() -> topPane.getChildren()[1]));
        assertSame(detail(content), sashChildren[1]);
        var weights = ui(sash::getWeights);
        assertEquals(2, weights.length);
        assertTrue("the table must start at roughly two thirds of the height", weights[0] > weights[1]);
    }

    @Test
    public void selection_updatesDetailWithPlainText() {
        // GIVEN a content with a short and a long guideline
        var content = content(List.of(FIRST, LONG));
        var table = table(content);
        var detail = detail(content);

        // THEN the initial selection (0) shows the plain text — no number, no date prefix
        assertEquals(FIRST.text(), ui(detail::getText));

        // WHEN row 2 is selected
        selectRow(table, 1);

        // THEN the detail shows the plain text of the long entry — the full text, untruncated
        assertEquals(LONG.text(), ui(detail::getText));
        assertTrue("fixture must make the untruncated text observable", LONG.text().length() > 100);
    }

    /**
     * The content opens with the first row preselected and its text in the detail. The focus is
     * deliberately not asserted here: SWT focus is not observable in the PDE harness (ADR-0080) and
     * on cocoa the queued focus request is only served while the event loop is idle — focus on open
     * is accepted by user smoke (org.sterl.llmpeon/docs/agent-memory-dialog.md). The production
     * path {@code focusTableInitially} stays as it is.
     */
    @Test
    public void content_opensWithTheFirstRowSelectedAndItsTextInTheDetail() {
        var content = content(List.of(FIRST));

        assertEquals("the first row must be selected on open",
                0, ui(() -> table(content).getSelectionIndex()).intValue());
        assertEquals("the detail must show the first guideline's text on open",
                FIRST.text(), ui(() -> detail(content).getText()));
    }

    /**
     * The selection follows the GUIDELINE, not the row position: after a sort the same
     * guideline object stays selected (at its new row) and the detail keeps its text. Guards
     * against a refresh that re-picks "row 0" instead of the tracked selection.
     */
    @Test
    public void selection_followsTheGuidelineWhenSorting() {
        // GIVEN guidelines whose text order differs from the slot order
        var charlie = new WorkspaceGuideline("charlie", "2026-01-01"); // slot 1
        var alpha = new WorkspaceGuideline("alpha", "2026-01-03");     // slot 2
        var bravo = new WorkspaceGuideline("bravo", "2026-01-02");     // slot 3
        var content = content(List.of(charlie, alpha, bravo));
        var table = table(content);
        var detail = detail(content);

        // THEN the dialog opens with the first row selected — charlie (slot 1)
        assertEquals(0, ui(table::getSelectionIndex).intValue());
        assertEquals(charlie.text(), ui(detail::getText));

        // WHEN the Text header is clicked, the rows sort by text: alpha, bravo, charlie
        var columns = ui(() -> table.getColumns());
        clickHeader(columns[3]);

        // THEN the selection stayed on the SAME guideline object — charlie moved to row 3
        assertEquals(2, ui(table::getSelectionIndex).intValue());
        assertSame("the selection must stay on the same guideline object, not the new row 0",
                charlie, ui(() -> table.getItem(2).getData()));
        assertEquals("the detail must keep the selected guideline's text",
                charlie.text(), ui(detail::getText));
    }

    /**
     * A sort refresh rewrites the rows but the selected text does not change — an unconditional
     * {@code StyledText.setText} would reset the scroll position and the text marking even then.
     * The detail must only be re-set when its text actually differs.
     */
    @Test
    public void sortRefresh_detailKeepsScrollAndMarkingWhenTextUnchanged() {
        // GIVEN guidelines whose text order differs from the slot order, first row selected
        var charlie = new WorkspaceGuideline("charlie", "2026-01-01"); // slot 1
        var alpha = new WorkspaceGuideline("alpha", "2026-01-03");     // slot 2
        var bravo = new WorkspaceGuideline("bravo", "2026-01-02");     // slot 3
        var content = content(List.of(charlie, alpha, bravo));
        var table = table(content);
        var detail = detail(content);
        assertEquals(charlie.text(), ui(detail::getText));

        // GIVEN a marked range in the detail (user copied part of the text)
        ui(() -> {
            detail.setSelection(0, charlie.text().length());
            return null;
        });
        assertEquals(charlie.text().length(), ui(() -> detail.getSelectionRange().y).intValue());

        // WHEN a sort refresh rewrites the rows with the SAME selected guideline's text
        var columns = ui(() -> table.getColumns());
        clickHeader(columns[3]);

        // THEN the marking survived the refresh — setText would have cleared it to 0
        assertEquals("the detail marking must survive a refresh with unchanged text",
                charlie.text().length(), ui(() -> detail.getSelectionRange().y).intValue());
        assertEquals(0, ui(() -> detail.getSelectionRange().x).intValue());
        assertEquals(charlie.text(), ui(detail::getText));
    }

    @Test
    public void emptyMemory_showsNoMemoryStored() {
        // WHEN the content is built without guidelines
        var content = content(List.of());

        // THEN the table stays empty and the detail area says "no memory stored"
        assertEquals(0, ui(() -> table(content).getItemCount()).intValue());
        assertEquals("no memory stored", ui(() -> detail(content).getText()));
    }

    @Test
    public void filterField_narrowsRowsBySlotDateOrTextAndClearRestoresAll() {
        // GIVEN three guidelines matchable by text, slot and date. The fixture dates avoid the
        // digit "2" so that filter "2" can only hit a slot number.
        var zebra = new WorkspaceGuideline("zebra stripes", "1991-05-11"); // slot 1
        var apple = new WorkspaceGuideline("apple pie", "1993-07-04");     // slot 2
        var mango = new WorkspaceGuideline("mango tart", "1994-06-03");    // slot 3
        var content = content(List.of(zebra, apple, mango));
        var table = table(content);
        var filter = filter(content);

        // THEN the filter field carries the platform filter style exactly (e4
        // FilteredTree.doCreateFilterText, as in the Tasks and Error Log views). The explicit
        // ICON_SEARCH bit is load-bearing: on GTK3 the Text ctor removes GtkSearchEntry's
        // native in-field "find" icon unless it is set. Pixel rendering is the platform's job.
        var style = ui(filter::getStyle);
        assertEquals("the filter must use the platform search-entry style bits",
                SWT.SINGLE | SWT.BORDER | SWT.SEARCH | SWT.ICON_CANCEL | SWT.ICON_SEARCH,
                style & (SWT.SINGLE | SWT.BORDER | SWT.SEARCH | SWT.ICON_CANCEL | SWT.ICON_SEARCH));
        assertEquals("type filter text", ui(filter::getMessage));
        assertEquals(3, ui(() -> table.getItemCount()).intValue());

        // WHEN typing a text substring in upper case, only the match stays — case-insensitive
        typeFilter(filter, "APPLE");
        assertEquals(List.of("apple pie"), columnTexts(table, 3));

        // WHEN filtering by slot number, the slot-2 row stays — its fixed slot unchanged
        typeFilter(filter, "2");
        assertEquals(List.of("2"), columnTexts(table, 1));
        assertEquals(List.of("apple pie"), columnTexts(table, 3));

        // WHEN filtering by a date fragment, only that entry stays
        typeFilter(filter, "1994");
        assertEquals(List.of("mango tart"), columnTexts(table, 3));

        // WHEN the filter is cleared, all rows return in the current order (slot ascending)
        typeFilter(filter, "");
        assertEquals(List.of("1", "2", "3"), columnTexts(table, 1));
        assertEquals(List.of("zebra stripes", "apple pie", "mango tart"), columnTexts(table, 3));
    }

    @Test
    public void sortWhileFilterActive_sortsTheVisibleRowsKeepingSlots() {
        // GIVEN guidelines whose text order differs from the slot order
        var zebra = new WorkspaceGuideline("zebra stripes", "2026-01-01"); // slot 1
        var apple = new WorkspaceGuideline("apple pie", "2026-01-02");     // slot 2
        var mango = new WorkspaceGuideline("mango tart", "2026-01-03");    // slot 3
        var content = content(List.of(zebra, apple, mango));
        var table = table(content);
        var columns = ui(() -> table.getColumns());
        var filter = filter(content);

        // WHEN a filter matches all rows and the Text header is clicked
        typeFilter(filter, "a");
        clickHeader(columns[3]);
        // THEN the visible rows sort by text while every row keeps its fixed slot
        assertEquals(List.of("apple pie", "mango tart", "zebra stripes"), columnTexts(table, 3));
        assertEquals(List.of("2", "3", "1"), columnTexts(table, 1));
        assertSame(columns[3], ui(table::getSortColumn));

        // WHEN the filter is narrowed to one row, the sort order still holds for what is visible
        typeFilter(filter, "zeb");
        assertEquals(List.of("zebra stripes"), columnTexts(table, 3));
    }

    @Test
    public void filterField_selectedRowFilteredAway_detailClearsAndReturnsWhenVisibleAgain() {
        // GIVEN two guidelines and row 2 selected
        var content = content(List.of(FIRST, SECOND));
        var table = table(content);
        var detail = detail(content);
        selectRow(table, 1);
        assertEquals(SECOND.text(), ui(detail::getText));

        // WHEN a filter hides the selected row, the table deselects and the detail clears
        typeFilter(filter(content), "first");
        assertEquals(1, ui(() -> table.getItemCount()).intValue());
        assertEquals(-1, ui(table::getSelectionIndex).intValue());
        assertEquals("", ui(detail::getText));

        // WHEN the filter is cleared, the guideline is reselected — same object — and its
        // text returns to the detail
        typeFilter(filter(content), "");
        assertEquals(1, ui(table::getSelectionIndex).intValue());
        assertSame("the selection must return to the same guideline object",
                SECOND, ui(() -> table.getItem(1).getData()));
        assertEquals(SECOND.text(), ui(detail::getText));
    }

    @Test
    public void headerClicks_sortRowsButEveryRowKeepsItsFixedSlotNumber() {
        // GIVEN guidelines whose slot, date and text orders all differ
        var charlie = new WorkspaceGuideline("charlie", "2026-01-01"); // slot 1
        var alpha = new WorkspaceGuideline("alpha", "2026-01-03");     // slot 2
        var bravo = new WorkspaceGuideline("bravo", "2026-01-02");     // slot 3
        var content = content(List.of(charlie, alpha, bravo));
        var table = table(content);
        var columns = ui(() -> table.getColumns());

        // THEN the default order is slot ascending (= insertion order)
        assertEquals(List.of("1", "2", "3"), columnTexts(table, 1));
        // THEN the sort marker starts on the slot column, ascending
        assertSame("the default sort marker must sit on the slot column", columns[1], ui(table::getSortColumn));
        assertEquals(SWT.UP, ui(table::getSortDirection).intValue());

        // WHEN the Text header is clicked, rows sort by text (case-insensitive)...
        clickHeader(columns[3]);
        assertEquals(List.of("alpha", "bravo", "charlie"), columnTexts(table, 3));
        // ...but every row keeps its fixed slot — the AI reference number never moves
        assertEquals(List.of("2", "3", "1"), columnTexts(table, 1));
        // THEN the marker follows the sorted column, ascending
        assertSame(columns[3], ui(table::getSortColumn));
        assertEquals(SWT.UP, ui(table::getSortDirection).intValue());

        // WHEN the same header is clicked again, the order reverses
        clickHeader(columns[3]);
        assertEquals(List.of("charlie", "bravo", "alpha"), columnTexts(table, 3));
        assertEquals(List.of("1", "3", "2"), columnTexts(table, 1));
        // THEN the marker flips to descending on the same column
        assertSame(columns[3], ui(table::getSortColumn));
        assertEquals(SWT.DOWN, ui(table::getSortDirection).intValue());

        // WHEN the Created At header is clicked, rows sort chronologically (ISO dates)
        clickHeader(columns[2]);
        assertEquals(List.of("2026-01-01", "2026-01-02", "2026-01-03"), columnTexts(table, 2));
        assertEquals(List.of("1", "3", "2"), columnTexts(table, 1));
        assertSame(columns[2], ui(table::getSortColumn));
        assertEquals(SWT.UP, ui(table::getSortDirection).intValue());

        // WHEN the slot header is clicked, the order returns to slot ascending
        clickHeader(columns[1]);
        assertEquals(List.of("1", "2", "3"), columnTexts(table, 1));
        assertSame(columns[1], ui(table::getSortColumn));
        assertEquals(SWT.UP, ui(table::getSortDirection).intValue());

        // THEN a table resize does not disturb the sorted order
        ui(() -> {
            table.setSize(400, 100);
            table.notifyListeners(SWT.Resize, new Event());
            return null;
        });
        assertEquals(List.of("1", "2", "3"), columnTexts(table, 1));

        // THEN the detail follows the SELECTED row's guideline, not a row position:
        // after the slot sort, row 2 is bravo (slot 3)
        selectRow(table, 2);
        assertEquals(bravo.text(), ui(() -> detail(content).getText()));
    }

    @Test
    public void firstClickOnTheSlotHeader_reversesTheDefaultOrder() {
        // GIVEN the default order, marked as slot ascending
        var content = content(List.of(FIRST, SECOND));
        var table = table(content);
        var columns = ui(() -> table.getColumns());

        // WHEN the slot header is clicked for the first time
        clickHeader(columns[1]);

        // THEN the order and the marker reverse
        assertEquals(List.of("2", "1"), columnTexts(table, 1));
        assertEquals(SWT.DOWN, ui(table::getSortDirection).intValue());
    }

    /**
     * The detail hands its caret a transparent image to hide the blink. The cocoa caret paints
     * through that image's handle, so the image has to be handed over before it is freed — freeing
     * it while the caret still points at it ends in an "Unhandled event loop exception" on close
     * (R-AMD-2, org.sterl.llmpeon/docs/agent-memory-dialog.md). Needs no OS focus.
     */
    // UC-AMD-2
    @Test
    public void detailDispose_caretNeverHoldsAFreedImage() {
        // GIVEN a detail showing one guideline, its caret holding the dialog's image
        var content = content(List.of(FIRST));
        var detail = detail(content);
        var caret = ui(detail::getCaret);
        var image = ui(caret::getImage);
        assertTrue("the caret must hold a live image before the detail goes away — without it "
                + "nothing below is observable", image != null && !image.isDisposed());

        // WHEN the detail is released, watching the moment the caret itself is released
        var probeRan = new boolean[1];
        var pointsAtAFreedImage = new boolean[1];
        ui(() -> {
            caret.addDisposeListener(e -> {
                probeRan[0] = true;
                var held = caret.getImage();
                pointsAtAFreedImage[0] = held != null && held.isDisposed();
            });
            detail.dispose();
            return null;
        });

        // THEN the caret gives up the image before it is freed, and the image is freed with the
        // detail (the dialog is its only owner)
        assertTrue("the probe must observe the caret's release, otherwise nothing was measured",
                probeRan[0]);
        assertFalse("the caret must not be released while it still points at a freed image",
                pointsAtAFreedImage[0]);
        assertTrue("the dialog owns the caret image and must free it with the detail",
                image.isDisposed());
    }

    private void clickHeader(TableColumn column) {
        ui(() -> {
            var click = new Event();
            click.widget = column;
            column.notifyListeners(SWT.Selection, click);
            return null;
        });
    }

    private void typeFilter(Text filter, String query) {
        ui(() -> {
            filter.setText(query);
            return null;
        });
    }

    private List<String> columnTexts(Table table, int column) {
        return ui(() -> java.util.Arrays.stream(table.getItems())
                .map(item -> item.getText(column)).toList());
    }

    private Table table(AgentMemoryDialog.Content content) {
        return ui(() -> (Table) topPane(content).getChildren()[1]);
    }

    private Text filter(AgentMemoryDialog.Content content) {
        return ui(() -> (Text) topPane(content).getChildren()[0]);
    }

    private Composite topPane(AgentMemoryDialog.Content content) {
        return ui(() -> (Composite) sash(content).getChildren()[0]);
    }

    private StyledText detail(AgentMemoryDialog.Content content) {
        return ui(() -> (StyledText) sash(content).getChildren()[1]);
    }

    private SashForm sash(AgentMemoryDialog.Content content) {
        return ui(() -> (SashForm) content.composite().getChildren()[0]);
    }

    private void selectRow(Table table, int row) {
        ui(() -> {
            table.setSelection(row);
            table.notifyListeners(SWT.Selection, new Event());
            return null;
        });
    }

    /**
     * A widget somewhere below {@code parent}, found by a property instead of a child index: a
     * foreign control must never shift our assertions by being added.
     */
    private static <T extends Control> T findControl(Composite parent, Class<T> type,
            java.util.function.Predicate<T> matches) {
        for (var child : parent.getChildren()) {
            if (type.isInstance(child) && matches.test(type.cast(child))) {
                return type.cast(child);
            }
            if (child instanceof Composite composite) {
                var found = findControl(composite, type, matches);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** The dialog's own widgets, reached through its shell — the dialog exposes no getters for them. */
    private static Table tableOfShell(Composite dialogShell) {
        return findControl(dialogShell, Table.class, table -> true);
    }

    // UC-AMD-1
    @Test
    public void forgetSelected_removesTheSlotAndRenumbersTheRowsAndShowsTheNeighbour() {
        // GIVEN alpha, bravo, charlie with the row "bravo" selected
        var alpha = new WorkspaceGuideline("alpha", "2026-01-01");
        var bravo = new WorkspaceGuideline("bravo", "2026-01-02");
        var charlie = new WorkspaceGuideline("charlie", "2026-01-03");
        var store = new FakeStore(List.of(alpha, bravo, charlie));
        var content = content(store);
        selectRow(table(content), 1);
        assertEquals("the selection must point at bravo's slot",
                2, ui(content::selectedSlot).intValue());

        // WHEN bravo is forgotten
        forget(content);

        // THEN the store holds alpha and charlie — slots are positional, everything below shifts up
        assertEquals(List.of(alpha, charlie), store.read());
        // THEN the table shows two rows, renumbered from the re-read store
        assertEquals(List.of("1", "2"), columnTexts(table(content), 1));
        assertEquals(List.of("alpha", "charlie"), columnTexts(table(content), 3));
        // THEN the guideline that now sits at the deleted position is selected and shown
        assertEquals(1, ui(() -> table(content).getSelectionIndex()).intValue());
        assertSame(charlie, ui(() -> table(content).getItem(1).getData()));
        assertEquals(charlie.text(), ui(() -> detail(content).getText()));
    }

    // UC-AMD-1
    @Test
    public void forgetSelected_onTheLastRow_selectsTheNewLastRow() {
        // GIVEN three guidelines with the last row selected
        var third = new WorkspaceGuideline("third", "2026-01-03");
        var store = new FakeStore(List.of(FIRST, SECOND, third));
        var content = content(store);
        selectRow(table(content), 2);

        // WHEN the last guideline is forgotten
        forget(content);

        // THEN the new last row is selected — the user never stands on a row that is not there
        assertEquals(List.of(FIRST.text(), SECOND.text()), columnTexts(table(content), 3));
        assertEquals(1, ui(() -> table(content).getSelectionIndex()).intValue());
        assertEquals(SECOND.text(), ui(() -> detail(content).getText()));
    }

    // UC-AMD-1
    @Test
    public void forgetSelected_onTheOnlyGuideline_showsNoMemoryStored() {
        // GIVEN a single guideline, preselected on open
        var store = new FakeStore(List.of(FIRST));
        var content = content(store);
        assertEquals(1, ui(content::selectedSlot).intValue());

        // WHEN it is forgotten
        forget(content);

        // THEN store, table and detail agree on the empty state
        assertEquals(List.of(), store.read());
        assertEquals(0, ui(() -> table(content).getItemCount()).intValue());
        assertEquals("no memory stored", ui(() -> detail(content).getText()));
        // THEN nothing points at a slot any more
        assertEquals(-1, ui(content::selectedSlot).intValue());
    }

    // UC-AMD-1
    @Test
    public void forgetSelected_keepsFilterAndSortOrder() {
        // GIVEN an active filter and a text sort (apple, mango, zebra) with mango selected. The
        // fixture dates avoid "a" and digits of the slot order, so only the text can match here.
        var zebra = new WorkspaceGuideline("zebra stripes", "1991-05-11"); // slot 1
        var apple = new WorkspaceGuideline("apple pie", "1993-07-04");     // slot 2
        var mango = new WorkspaceGuideline("mango tart", "1994-06-03");    // slot 3
        var store = new FakeStore(List.of(zebra, apple, mango));
        var content = content(store);
        typeFilter(filter(content), "a");
        clickHeader(ui(() -> table(content).getColumns())[3]);
        selectRow(table(content), 1);
        assertEquals("the fixture must sort by text with mango (slot 3) in the middle row",
                3, ui(content::selectedSlot).intValue());

        // WHEN mango is forgotten
        forget(content);

        // THEN filter and sort order survived, and the slots are the re-read store's: apple is
        // slot 2 and zebra slot 1, in the text-sorted row order — never the row number
        assertEquals("a", ui(() -> filter(content).getText()));
        assertEquals(List.of("apple pie", "zebra stripes"), columnTexts(table(content), 3));
        assertEquals(List.of("2", "1"), columnTexts(table(content), 1));
        assertSame("the sort marker must stay on the text column",
                ui(() -> table(content).getColumns())[3], ui(() -> table(content).getSortColumn()));
    }

    // UC-AMD-1
    @Test
    public void forgetSelected_reReadsTheStoreInsteadOfACopy() {
        // GIVEN a guideline stored on the side, after the dialog was built
        var third = new WorkspaceGuideline("third", "2026-01-03");
        var store = new FakeStore(List.of(FIRST, SECOND));
        var content = content(store);
        ui(() -> {
            store.add(third);
            return null;
        });

        // WHEN the selected guideline is forgotten
        forget(content);

        // THEN the table shows what the store holds now — including the entry the dialog never had
        assertEquals(List.of(SECOND.text(), third.text()), columnTexts(table(content), 3));
        assertEquals(List.of("1", "2"), columnTexts(table(content), 1));
    }

    // UC-AMD-1
    @Test
    public void selectedSlot_isMinusOneWithoutSelection() {
        // GIVEN an empty store — nothing can be pointed at
        var content = content(List.of());

        assertEquals(-1, ui(content::selectedSlot).intValue());
    }

    // UC-AMD-1
    @Test
    public void trashButton_forgetsTheSelectedGuidelineInOneClick() {
        // GIVEN an opened dialog over alpha, bravo with bravo selected. create() without open():
        // the full dialog incl. its button bar, but no modal loop the harness could wait on.
        var alpha = new WorkspaceGuideline("alpha", "2026-01-01");
        var bravo = new WorkspaceGuideline("bravo", "2026-01-02");
        var store = new FakeStore(List.of(alpha, bravo));
        var dialog = new AgentMemoryDialog(shell, store::read, store::forget);
        dialog.setBlockOnOpen(false);
        try {
            var dialogShell = ui(() -> {
                shell.open();
                dialog.create();
                return dialog.getShell();
            });
            var forgetButton = ui(() -> findControl(dialogShell, Button.class,
                    button -> FORGET_TOOLTIP.equals(button.getToolTipText())));
            var table = ui(() -> tableOfShell(dialogShell));
            assertNotNull("the button bar must carry the trash button", forgetButton);
            // THEN it sits in the button bar as a labelled button like OK, not as a bare glyph
            assertEquals("the forget button must carry its label", FORGET_LABEL, ui(forgetButton::getText));
            assertNull("the forget button must not set an image", ui(forgetButton::getImage));
            assertNotNull("the dialog must show its table", table);
            selectRow(table, 1);
            assertTrue("a selection must enable the trash button", ui(forgetButton::getEnabled));

            // WHEN the trash is clicked
            ui(() -> {
                forgetButton.notifyListeners(SWT.Selection, new Event());
                return null;
            });

            // THEN the guideline is gone from the store and from the table — one click, no asking
            assertEquals(List.of(alpha), store.read());
            assertEquals(List.of("alpha"), columnTexts(table, 3));
            // THEN the dialog is still open and OK is untouched (found by its label — Dialog's
            // getButton(int) is protected)
            assertFalse("forgetting must not close the dialog", ui(dialogShell::isDisposed));
            var ok = ui(() -> findControl(dialogShell, Button.class,
                    button -> IDialogConstants.OK_LABEL.equals(button.getText())));
            assertNotNull("OK must still be there with its label", ok);
        } finally {
            close(dialog);
        }
    }

    // UC-AMD-1
    @Test
    public void forgetButton_disabledWithoutSelection() {
        // GIVEN an opened dialog over an empty store — nothing is selected
        var dialog = new AgentMemoryDialog(shell, () -> List.of(), slot -> { });
        dialog.setBlockOnOpen(false);
        try {
            var dialogShell = ui(() -> {
                shell.open();
                dialog.create();
                return dialog.getShell();
            });
            var forgetButton = ui(() -> findControl(dialogShell, Button.class,
                    button -> FORGET_TOOLTIP.equals(button.getToolTipText())));
            assertNotNull("the button bar must carry the trash button", forgetButton);

            // THEN it is dull: nothing can be forgotten that nothing points at
            assertFalse("without a selection the trash button must be disabled",
                    ui(forgetButton::getEnabled));
        } finally {
            close(dialog);
        }
    }

    /**
     * The button bar listens to the content's selection changes (R-AMD-1: no selection means a
     * disabled button), so the enablement must follow the last guideline being forgotten.
     */
    // UC-AMD-1
    @Test
    public void forgetButton_disabledAfterTheOnlyGuidelineIsForgotten() {
        // GIVEN an opened dialog over one guideline: sharp, since its row is preselected
        var store = new FakeStore(List.of(FIRST));
        var dialog = new AgentMemoryDialog(shell, store::read, store::forget);
        dialog.setBlockOnOpen(false);
        try {
            var dialogShell = ui(() -> {
                shell.open();
                dialog.create();
                return dialog.getShell();
            });
            var forgetButton = ui(() -> findControl(dialogShell, Button.class,
                    button -> FORGET_TOOLTIP.equals(button.getToolTipText())));
            var detail = ui(() -> findControl(dialogShell, StyledText.class, styled -> true));
            assertNotNull("the button bar must carry the trash button", forgetButton);
            assertNotNull("the dialog must show its detail pane", detail);
            assertTrue("the preselected row makes the button sharp", ui(forgetButton::getEnabled));

            // WHEN that only guideline is forgotten through the button
            ui(() -> {
                forgetButton.notifyListeners(SWT.Selection, new Event());
                return null;
            });

            // THEN the empty state shows and the button is dull — the end state R-AMD-1 names
            assertEquals(List.of(), store.read());
            assertEquals("no memory stored", ui(detail::getText));
            assertFalse("after the last guideline nothing is left to forget",
                    ui(forgetButton::getEnabled));
        } finally {
            close(dialog);
        }
    }

    /**
     * The other direction of the same wiring: a selection the filter hides dulls the button, and a
     * row that becomes visible and selected makes it sharp again.
     */
    // UC-AMD-1
    @Test
    public void forgetButton_followsSelectionThroughTheFilter() {
        // GIVEN an opened dialog whose filter hides every row
        var store = new FakeStore(List.of(FIRST, SECOND));
        var dialog = new AgentMemoryDialog(shell, store::read, store::forget);
        dialog.setBlockOnOpen(false);
        try {
            var dialogShell = ui(() -> {
                shell.open();
                dialog.create();
                return dialog.getShell();
            });
            var forgetButton = ui(() -> findControl(dialogShell, Button.class,
                    button -> FORGET_TOOLTIP.equals(button.getToolTipText())));
            // the dialog's only Text is the filter field — the detail pane is a StyledText
            var filterField = ui(() -> findControl(dialogShell, Text.class, text -> true));
            var table = ui(() -> tableOfShell(dialogShell));
            assertNotNull("the button bar must carry the trash button", forgetButton);
            assertNotNull("the dialog must show its filter field", filterField);
            assertNotNull("the dialog must show its table", table);

            ui(() -> {
                filterField.setText("nothing matches");
                return null;
            });
            assertEquals(0, ui(table::getItemCount).intValue());
            assertFalse("a selection the filter hides cannot be pointed at",
                    ui(forgetButton::getEnabled));

            // WHEN the filter is cleared, so a row is visible and selected again
            ui(() -> {
                filterField.setText("");
                return null;
            });

            // THEN
            assertEquals(2, ui(table::getItemCount).intValue());
            assertEquals(0, ui(table::getSelectionIndex).intValue());
            assertTrue("a selection makes the button sharp again", ui(forgetButton::getEnabled));
        } finally {
            close(dialog);
        }
    }


    /**
     * Forgetting the only visible row of an active filter leaves the list empty while the store is
     * not — the detail must not keep showing the text of the guideline that is gone
     * (org.sterl.llmpeon/docs/agent-memory-dialog.md, "if filtered away, the detail pane clears").
     */
    // UC-AMD-1
    @Test
    public void forgetSelected_whenTheFilterLeavesNothingVisible_detailClears() {
        // GIVEN three guidelines and a filter that leaves exactly one visible, that one selected
        var zebra = new WorkspaceGuideline("zebra stripes", "1991-05-11"); // slot 1
        var apple = new WorkspaceGuideline("apple pie", "1993-07-04");     // slot 2
        var mango = new WorkspaceGuideline("mango tart", "1994-06-03");    // slot 3
        var store = new FakeStore(List.of(zebra, apple, mango));
        var content = content(store);
        typeFilter(filter(content), "mango");
        selectRow(table(content), 0);
        assertEquals("mango tart", ui(() -> detail(content).getText()));

        // WHEN that visible guideline is forgotten
        forget(content);

        // THEN the table is empty, nothing points at a slot
        assertEquals(List.of(zebra, apple), store.read());
        assertEquals(0, ui(() -> table(content).getItemCount()).intValue());
        assertEquals(-1, ui(content::selectedSlot).intValue());
        // THEN the detail is empty — no text of the forgotten guideline may stay on screen
        assertEquals("", ui(() -> detail(content).getText()));
    }

    /**
     * A refused storage write forgets nothing and never leaves the dialog: the failure stays out of
     * the event loop, the list keeps showing what it showed
     * (org.sterl.llmpeon/docs/agent-memory-dialog.md, R-AMD-1).
     */
    // UC-AMD-1
    @Test
    public void forgetSelected_whenTheStoreFailsKeepsTheListAndThrowsNothing() {
        // GIVEN two guidelines and a forget operation that fails (refused preferences flush)
        var store = new FakeStore(List.of(FIRST, SECOND));
        var content = ui(() -> AgentMemoryDialog.createContent(new Composite(shell, SWT.NONE),
                store::read, slot -> {
                    throw new RuntimeException("preferences flush refused");
                }));
        selectRow(table(content), 0);

        // WHEN the selected guideline is forgotten — nothing may be thrown at the caller
        forget(content);

        // THEN nothing was forgotten: the store and every visible row stand
        assertEquals(List.of(FIRST, SECOND), store.read());
        assertEquals(List.of(FIRST.text(), SECOND.text()), columnTexts(table(content), 3));
        assertEquals(1, ui(content::selectedSlot).intValue());
    }


    private void forget(AgentMemoryDialog.Content content) {
        ui(() -> {
            content.forgetSelected();
            return null;
        });
    }

    private void close(AgentMemoryDialog dialog) {
        ui(() -> {
            var shell = dialog.getShell();
            if (shell != null && !shell.isDisposed()) {
                dialog.close();
            }
            return null;
        });
    }

    /**
     * The two operations the dialog is handed, on a plain list with the store's contract: 1-based
     * slots, out-of-range forgets remove nothing.
     */
    private static final class FakeStore {

        private final List<WorkspaceGuideline> slots = new ArrayList<>();

        FakeStore(List<WorkspaceGuideline> guidelines) {
            slots.addAll(guidelines);
        }

        List<WorkspaceGuideline> read() {
            return List.copyOf(slots);
        }

        void add(WorkspaceGuideline guideline) {
            slots.add(guideline);
        }

        void forget(int slot) {
            if (slot >= 1 && slot <= slots.size()) {
                slots.remove(slot - 1);
            }
        }
    }

    private AgentMemoryDialog.Content content(List<WorkspaceGuideline> guidelines) {
        return content(new FakeStore(guidelines));
    }

    private AgentMemoryDialog.Content content(FakeStore store) {
        return ui(() -> AgentMemoryDialog.createContent(new Composite(shell, SWT.NONE),
                store::read, store::forget));
    }
}
