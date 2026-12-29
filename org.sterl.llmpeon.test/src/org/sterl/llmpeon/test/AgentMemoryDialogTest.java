package org.sterl.llmpeon.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.widgets.Composite;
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

    @Test
    public void content_showsSlotDateAndTextColumns() {
        // WHEN the content is built on a parent
        var content = ui(() -> AgentMemoryDialog.createContent(new Composite(shell, SWT.NONE), List.of(FIRST)));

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
        var content = ui(() -> AgentMemoryDialog.createContent(new Composite(shell, SWT.NONE), many));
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
        var content = ui(() -> AgentMemoryDialog.createContent(new Composite(shell, SWT.NONE), guidelines));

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
        var content = ui(() -> AgentMemoryDialog.createContent(new Composite(shell, SWT.NONE), List.of(FIRST)));

        // THEN the single child is a vertical SashForm (horizontal draggable divider,
        // table on top / detail below — like the divider between Eclipse views stacked vertically)
        var children = ui(() -> content.getChildren());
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
        var content = ui(() -> AgentMemoryDialog.createContent(new Composite(shell, SWT.NONE), List.of(FIRST, LONG)));
        var table = table(content);
        var detail = detail(content);

        // THEN the initial selection (0) shows the plain text — no number, no date prefix
        assertEquals(FIRST.text(), ui(detail::getText));

        // WHEN row 2 is selected
        ui(() -> {
            table.setSelection(1);
            table.notifyListeners(SWT.Selection, new Event());
            return null;
        });

        // THEN the detail shows the plain text of the long entry — the full text, untruncated
        assertEquals(LONG.text(), ui(detail::getText));
        assertTrue("fixture must make the untruncated text observable", LONG.text().length() > 100);
    }

    /**
     * The dialog must open with the focus on the table, not the filter field — otherwise the
     * "type filter text" prompt vanishes the moment the dialog appears. Pins the seam the
     * dialog's createDialogArea wires in (one visible line): open shell + content + the focus
     * call, pump the event loop the way Window.open does, and the table holds the focus — with
     * the first row selected and its text in the detail.
     */
    @Test
    public void dialogArea_opensWithFocusOnTheTableNotTheFilter() {
        ui(() -> {
            shell.open();
            var content = AgentMemoryDialog.createContent(shell, List.of(FIRST));
            var table = table(content);
            var detail = detail(content);

            AgentMemoryDialog.focusTableInitially(content);

            // Window.open() runs its readAndDispatch loop after shell.open() — the asyncExec
            // queued by the focus call lands there, after GTK's initial focus assignment
            for (int i = 0; i < 500 && !table.isFocusControl(); i++) {
                if (!display.readAndDispatch()) {
                    break;
                }
            }
            // drain a few more events so a late GTK focus steal-back cannot hide
            for (int i = 0; i < 20 && display.readAndDispatch(); i++) {
                // keep draining
            }
            assertSame("the table must hold the initial focus, not the filter field",
                    table, display.getFocusControl());
            assertEquals("the first row must be selected on open",
                    0, ui(table::getSelectionIndex).intValue());
            assertEquals("the detail must show the first guideline's text on open",
                    FIRST.text(), ui(detail::getText));
            return null;
        });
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
        var content = ui(() -> AgentMemoryDialog.createContent(new Composite(shell, SWT.NONE),
                List.of(charlie, alpha, bravo)));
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
        var content = ui(() -> AgentMemoryDialog.createContent(new Composite(shell, SWT.NONE),
                List.of(charlie, alpha, bravo)));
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
        var content = ui(() -> AgentMemoryDialog.createContent(new Composite(shell, SWT.NONE), List.of()));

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
        var content = ui(() -> AgentMemoryDialog.createContent(new Composite(shell, SWT.NONE),
                List.of(zebra, apple, mango)));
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
        var content = ui(() -> AgentMemoryDialog.createContent(new Composite(shell, SWT.NONE),
                List.of(zebra, apple, mango)));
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
        var content = ui(() -> AgentMemoryDialog.createContent(new Composite(shell, SWT.NONE),
                List.of(FIRST, SECOND)));
        var table = table(content);
        var detail = detail(content);
        ui(() -> {
            table.setSelection(1);
            table.notifyListeners(SWT.Selection, new Event());
            return null;
        });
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
        var content = ui(() -> AgentMemoryDialog.createContent(new Composite(shell, SWT.NONE),
                List.of(charlie, alpha, bravo)));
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
        ui(() -> {
            table.setSelection(2);
            table.notifyListeners(SWT.Selection, new Event());
            return null;
        });
        assertEquals(bravo.text(), ui(() -> detail(content).getText()));
    }

    @Test
    public void firstClickOnTheSlotHeader_reversesTheDefaultOrder() {
        // GIVEN the default order, marked as slot ascending
        var content = ui(() -> AgentMemoryDialog.createContent(new Composite(shell, SWT.NONE),
                List.of(FIRST, SECOND)));
        var table = table(content);
        var columns = ui(() -> table.getColumns());

        // WHEN the slot header is clicked for the first time
        clickHeader(columns[1]);

        // THEN the order and the marker reverse
        assertEquals(List.of("2", "1"), columnTexts(table, 1));
        assertEquals(SWT.DOWN, ui(table::getSortDirection).intValue());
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

    private Table table(Composite content) {
        return ui(() -> (Table) topPane(content).getChildren()[1]);
    }

    private Text filter(Composite content) {
        return ui(() -> (Text) topPane(content).getChildren()[0]);
    }

    private Composite topPane(Composite content) {
        return ui(() -> (Composite) sash(content).getChildren()[0]);
    }

    private StyledText detail(Composite content) {
        return ui(() -> (StyledText) sash(content).getChildren()[1]);
    }

    private SashForm sash(Composite content) {
        return ui(() -> (SashForm) content.getChildren()[0]);
    }
}
