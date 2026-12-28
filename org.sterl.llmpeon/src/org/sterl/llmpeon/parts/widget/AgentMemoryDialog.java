package org.sterl.llmpeon.parts.widget;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.events.ControlListener;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.PaletteData;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.Text;
import org.jspecify.annotations.Nullable;
import org.sterl.llmpeon.shared.WorkspaceGuideline;

public class AgentMemoryDialog extends Dialog {

    private static final int INITIAL_WIDTH = 560;
    private static final int INITIAL_HEIGHT = 460;
    private static final int[] SASH_WEIGHTS = {2, 1};

    static final int SLOT_COLUMN_WIDTH = 40;
    static final int CREATED_COLUMN_WIDTH = 90;
    /** Only a fallback until the first layout resize reports the real width. */
    private static final int TEXT_COLUMN_INITIAL_WIDTH = 380;
    private static final int SPACER_COLUMN_WIDTH = 0;
    private static final int SLOT_COLUMN = 1;
    private static final int CREATED_COLUMN = 2;
    private static final int TEXT_COLUMN = 3;
    private static final String FILTER_MESSAGE = "type filter text";

    private final List<WorkspaceGuideline> guidelines;

    private AgentMemoryDialog(Shell parentShell, List<WorkspaceGuideline> guidelines) {
        super(parentShell);
        this.guidelines = guidelines;
        setShellStyle(getShellStyle() | SWT.RESIZE);
    }

    public static void open(Shell shell, List<WorkspaceGuideline> guidelines) {
        new AgentMemoryDialog(shell, guidelines).open();
    }

    @Override
    protected void configureShell(Shell shell) {
        super.configureShell(shell);
        shell.setText("Agent Memory");
        shell.setSize(INITIAL_WIDTH, INITIAL_HEIGHT);
    }

    @Override
    protected Control createDialogArea(Composite parent) {
        var area = (Composite) super.createDialogArea(parent);
        var content = createContent(area, guidelines);
        focusTableInitially(content);
        return content;
    }

    /**
     * Public seam for tests: {@code getChildren()[0]} is the {@link SashForm} whose children are
     * {@code [0]} the top pane (filter field + table) and {@code [1]} the detail text.
     */
    public static Composite createContent(Composite parent, List<WorkspaceGuideline> guidelines) {
        var content = new Composite(parent, SWT.NONE);
        content.setLayout(new GridLayout(1, false));
        content.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));

        var sash = new SashForm(content, SWT.VERTICAL);
        sash.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));

        var topPane = new Composite(sash, SWT.NONE);
        topPane.setLayout(new GridLayout(1, false));

        // GTK3: plain SWT.SEARCH removes the native icons — ICON_SEARCH/ICON_CANCEL must be passed explicitly.
        var filter = new Text(topPane,
                SWT.SINGLE | SWT.BORDER | SWT.SEARCH | SWT.ICON_CANCEL | SWT.ICON_SEARCH);
        filter.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
        filter.setMessage(FILTER_MESSAGE);

        var table = new Table(topPane, SWT.SINGLE | SWT.FULL_SELECTION | SWT.BORDER);
        table.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        table.setLinesVisible(true);
        table.setHeaderVisible(true);

        // Win32 quirk: column 0 ignores its alignment — a zero-width spacer shifts the slot
        // column to index 1, where SWT.RIGHT is honored on every platform.
        var spacerColumn = new TableColumn(table, SWT.NONE);
        spacerColumn.setWidth(SPACER_COLUMN_WIDTH);
        // A zero-width column must not be draggable, otherwise the user can pull it open
        // and the table grows a horizontal scrollbar for nothing.
        spacerColumn.setResizable(false);
        var slotColumn = new TableColumn(table, SWT.RIGHT);
        slotColumn.setText("#");
        slotColumn.setWidth(SLOT_COLUMN_WIDTH);
        var createdColumn = new TableColumn(table, SWT.NONE);
        createdColumn.setText("Created At");
        createdColumn.setWidth(CREATED_COLUMN_WIDTH);
        var textColumn = new TableColumn(table, SWT.NONE);
        textColumn.setText("Text");
        textColumn.setWidth(TEXT_COLUMN_INITIAL_WIDTH);

        // The detail is a StyledText, not a Text: a plain Text has no caret API at all, and a
        // focus-suppressed Text cannot receive Ctrl+C. StyledText is focusable — selection and
        // the native Ctrl+C binding work — and its caret can be gated (see hideCaret).
        var detail = new StyledText(sash, SWT.WRAP | SWT.V_SCROLL | SWT.MULTI | SWT.READ_ONLY);
        hideCaret(detail);

        // SWT has no Table.sort — the row model is reordered and the cells rewritten; each row
        // keeps its fixed slot number, the AI reference ("Remove guideline #3") never moves.
        var rows = new ArrayList<Row>();
        for (int i = 0; i < guidelines.size(); i++) {
            rows.add(new Row(i + 1, guidelines.get(i)));
        }
        var lastSelected = new WorkspaceGuideline[1];

        // Sorting works on the full row list; the table then shows the filtered subset, so the
        // sort order survives an active filter.
        Runnable refresh = () -> {
            String query = filter.getText();
            var visible = rows.stream().filter(row -> matches(row, query)).toList();
            // First refresh: pin the first visible guideline — a programmatic setSelection fires no SWT.Selection event, so the listener cannot record it.
            if (lastSelected[0] == null && !visible.isEmpty()) {
                lastSelected[0] = visible.get(0).guideline();
            }
            writeRows(table, detail, visible, lastSelected[0]);
        };
        filter.addModifyListener(e -> refresh.run());

        // The table itself holds the sort state: clicking the sorted column reverses it
        var sortListener = SelectionListener.widgetSelectedAdapter(e -> {
            var column = (TableColumn) e.widget;
            boolean ascending = table.getSortColumn() != column || table.getSortDirection() != SWT.UP;
            // Report the sort to SWT so the platform paints the arrow on the header
            table.setSortColumn(column);
            table.setSortDirection(ascending ? SWT.UP : SWT.DOWN);
            rows.sort(rowComparator(table.indexOf(column), ascending));
            refresh.run();
        });
        for (var header : List.of(slotColumn, createdColumn, textColumn)) {
            header.addSelectionListener(sortListener);
        }
        // The default order is slot ascending — mark it so the arrow is visible from the start
        table.setSortColumn(slotColumn);
        table.setSortDirection(SWT.UP);

        // The table is laid out only after creation, so track resizes instead of computing a
        // one-shot width.
        table.addControlListener(
                ControlListener.controlResizedAdapter(e -> fitTextColumn(table, textColumn)));

        // Weights need one entry per child — set only after both panes exist.
        sash.setWeights(SASH_WEIGHTS);

        table.addListener(SWT.Selection, e -> {
            int sel = table.getSelectionIndex();
            if (sel >= 0 && table.getItem(sel).getData() instanceof WorkspaceGuideline g) {
                lastSelected[0] = g;
                showDetail(detail, g.text());
            }
        });

        if (rows.isEmpty()) {
            detail.setText("no memory stored");
        } else {
            refresh.run();
        }
        return content;
    }

    private record Row(int slot, WorkspaceGuideline guideline) {
    }

    /**
     * Gives the Text column the width the other two leave over. The client area already excludes
     * the border and the visible scrollbars; getSize() arithmetic double-counts the platform border
     * and leaves the columns ~3px wider than the viewport, which shows a horizontal scrollbar.
     */
    private static void fitTextColumn(Table table, TableColumn textColumn) {
        int remaining = table.getClientArea().width - SPACER_COLUMN_WIDTH - SLOT_COLUMN_WIDTH
                - CREATED_COLUMN_WIDTH;
        if (remaining > 0) {
            textColumn.setWidth(remaining);
        }
    }

    private static Table tableOf(Composite content) {
        var sash = (SashForm) content.getChildren()[0];
        var topPane = (Composite) sash.getChildren()[0];
        return (Table) topPane.getChildren()[1];
    }

    /**
     * Moves the initial focus to the table, away from the filter field. The platform focuses the
     * first focusable control when the shell opens — the filter field, child 0 — which would swallow
     * the "type filter text" prompt before the user ever sees it. The asyncExec runs inside the
     * dialog's event loop, i.e. after {@code shell.open()} and the platform's initial focus
     * assignment. Public seam for tests, like {@link #createContent}.
     */
    public static void focusTableInitially(Composite content) {
        Table table = tableOf(content);
        content.getDisplay().asyncExec(() -> {
            if (!table.isDisposed()) {
                table.setFocus();
            }
        });
    }

    /**
     * Hides the caret while keeping the text selectable and copyable. Two gates, because
     * {@code setVisible(false)} alone does not hold — {@code updateCaretVisibility()} re-shows
     * the caret on every text change, resize and click. The durable gate is a fully transparent
     * caret image (ARGB32 alpha 0 paints untouched); {@code setVisible(false)} still stops the
     * blink timer. RTL text could re-show the caret — accepted, memory text is LTR.
     */
    private static void hideCaret(StyledText detail) {
        var transparent = new ImageData(1, 1, 32, new PaletteData(0xFF0000, 0xFF00, 0xFF));
        transparent.alpha = 0; // forces the ARGB32 surface; without it the image stays opaque RGB24
        var image = new Image(detail.getDisplay(), transparent);
        detail.addDisposeListener(e -> image.dispose());
        detail.getCaret().setImage(image);
        detail.getCaret().setVisible(false);
    }

    /**
     * Writes the visible rows into the table cells. The selection follows the guideline object,
     * not the row position: the selected guideline stays selected when it is still visible (its
     * text shows in the detail); when the filter hides it the table deselects and the detail
     * clears until the guideline becomes visible again.
     */
    private static void writeRows(Table table, StyledText detail, List<Row> rows,
            @Nullable WorkspaceGuideline selected) {
        // The visible row count changes with the filter — Table.getItem throws for an index
        // outside [0, itemCount), so resize first.
        table.setItemCount(rows.size());
        int sel = -1;
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            var g = row.guideline();
            var item = table.getItem(i);
            item.setData(g);
            if (g == selected) {
                sel = i;
            }
            item.setText(SLOT_COLUMN, String.valueOf(row.slot()));
            item.setText(CREATED_COLUMN, g.createdAt());
            // A table cell renders on one line — newlines would show as boxes.
            item.setText(TEXT_COLUMN, g.text().replaceAll("\\r\\n|\\r|\\n", " "));
        }
        if (selected == null) {
            return;
        }
        if (sel >= 0) {
            table.setSelection(sel);
        } else {
            table.deselectAll();
        }
        // A selection hidden by the filter must not leave a text behind that no row shows
        showDetail(detail, sel >= 0 ? selected.text() : "");
    }

    /**
     * {@code StyledText.setText} resets the scroll position and the text marking, so only set it
     * when the text actually changes.
     */
    private static void showDetail(StyledText detail, String text) {
        if (!text.equals(detail.getText())) {
            detail.setText(text);
        }
    }

    private static boolean matches(Row row, String query) {
        String q = query.toLowerCase();
        return String.valueOf(row.slot()).contains(q)
                || row.guideline().createdAt().contains(q)
                || row.guideline().text().toLowerCase().contains(q);
    }

    /** {@code List.sort} is stable — equal keys keep their previous relative order. */
    private static Comparator<Row> rowComparator(int column, boolean ascending) {
        Comparator<Row> cmp = switch (column) {
            case CREATED_COLUMN -> Comparator.comparing((Row row) -> row.guideline().createdAt());
            case TEXT_COLUMN -> Comparator.comparing(
                    (Row row) -> row.guideline().text(), String.CASE_INSENSITIVE_ORDER);
            default -> Comparator.comparingInt(Row::slot);
        };
        return ascending ? cmp : cmp.reversed();
    }

    @Override
    protected void createButtonsForButtonBar(Composite parent) {
        createButton(parent, IDialogConstants.OK_ID, IDialogConstants.OK_LABEL, true);
    }
}
