package org.sterl.llmpeon.parts.widget;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.events.ControlAdapter;
import org.eclipse.swt.events.ControlEvent;
import org.eclipse.swt.events.SelectionAdapter;
import org.eclipse.swt.events.SelectionEvent;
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
        topPane.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));

        // The platform filter look (e4 FilteredTree.doCreateFilterText, used by the Tasks and
        // Error Log views) is a single Text with these exact style bits. On GTK3 (this platform
        // runs SWT_GTK4=0) the Text ctor REMOVES GtkSearchEntry's native "find" icon unless
        // SWT.ICON_SEARCH is passed explicitly — plain SWT.SEARCH is what left the field
        // without a magnifier. The icon is drawn inside the entry by the widget itself.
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
        var sortColumn = new int[]{-1};
        var sortAscending = new boolean[]{true};
        var lastSelected = new WorkspaceGuideline[1];

        // Sorting works on the full row list; the table then shows the filtered subset, so the
        // sort order survives an active filter.
        Runnable refresh = () -> {
            var visible = new ArrayList<Row>();
            String query = filter.getText();
            for (var row : rows) {
                if (matches(row, query)) {
                    visible.add(row);
                }
            }
            writeRows(table, detail, visible, lastSelected[0]);
        };
        filter.addModifyListener(e -> refresh.run());

        for (var header : table.getColumns()) {
            if (header == spacerColumn) {
                continue;
            }
            header.addSelectionListener(new SelectionAdapter() {
                @Override
                public void widgetSelected(SelectionEvent e) {
                    int column = table.indexOf((TableColumn) e.widget);
                    if (sortColumn[0] == column) {
                        sortAscending[0] = !sortAscending[0];
                    } else {
                        sortColumn[0] = column;
                        sortAscending[0] = true;
                    }
                    // Report the sort to SWT so the platform paints the arrow on the header
                    table.setSortColumn((TableColumn) e.widget);
                    table.setSortDirection(sortAscending[0] ? SWT.UP : SWT.DOWN);
                    rows.sort(rowComparator(column, sortAscending[0]));
                    refresh.run();
                }
            });
        }
        // The default order is slot ascending — mark it so the arrow is visible from the start
        table.setSortColumn(slotColumn);
        table.setSortDirection(SWT.UP);

        // A horizontal scrollbar nobody asked for: GTK keeps its AUTOMATIC policy for the
        // horizontal axis even when H_SCROLL is not in the style (Table.createHandle sets it
        // unconditionally), so a first allocation that tips the columns a hair over the viewport
        // (the initial 380px text column) switches the bar on — and it never switches itself
        // back off. Kill the horizontal policy outright and keep the columns within the client
        // area (see {@link #fitTextColumn}).
        table.getHorizontalBar().setVisible(false);

        // The Text column takes the width the other two leave over — the table is laid out only
        // after creation, so track resizes instead of computing a one-shot width. The width comes
        // from the client area (already excludes the border AND the visible scrollbars) minus the
        // two fixed columns: deriving it from getSize() arithmetic double-counts the GTK border
        // (frame + line) and left the columns ~3px wider than the viewport — a horizontal
        // scrollbar nobody asked for.
        table.addControlListener(new ControlAdapter() {
            @Override
            public void controlResized(ControlEvent e) {
                fitTextColumn(table, textColumn);
            }
        });

        // Weights need one entry per child — set only after both panes exist.
        sash.setWeights(SASH_WEIGHTS);

        table.addListener(SWT.Selection, e -> {
            int sel = table.getSelectionIndex();
            if (sel >= 0 && table.getItem(sel).getData() instanceof WorkspaceGuideline g) {
                lastSelected[0] = g;
                detail.setText(g.text());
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

    /** The client area already excludes the border and the visible scrollbars — sizing from it
     *  cannot disagree with the viewport. */
    static void fitTextColumn(Table table, TableColumn textColumn) {
        int remaining = table.getClientArea().width - SPACER_COLUMN_WIDTH - SLOT_COLUMN_WIDTH
                - CREATED_COLUMN_WIDTH;
        if (remaining > 0) {
            textColumn.setWidth(remaining);
        }
    }

    static Table tableOf(Composite content) {
        var sash = (SashForm) content.getChildren()[0];
        var topPane = (Composite) sash.getChildren()[0];
        return (Table) topPane.getChildren()[1];
    }

    /**
     * Moves the initial focus to the table, away from the filter field. GTK focuses the first
     * focusable control when the shell opens — the filter field, child 0 — which would swallow
     * the "type filter text" prompt before the user ever sees it. The asyncExec runs inside the
     * dialog's event loop, i.e. after {@code shell.open()} and GTK's initial focus assignment.
     * Public seam for tests, like {@link #createContent}.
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
     * Hides the caret of the read-only detail while keeping the text selectable and copyable.
     *
     * <p>Two gates, because {@code setVisible(false)} alone does not hold on GTK3: every text
     * change, resize and click runs {@code updateCaretVisibility()}, which re-shows the caret
     * while it lies inside the client area. The durable gate is a fully transparent caret image
     * — {@code Canvas.drawCaret} paints the image branch whenever the caret has an image with
     * {@code mask == 0}, and an ARGB32 image with alpha 0 leaves every pixel untouched under
     * cairo's DIFFERENCE operator. {@code updateCaretVisibility} never resets the image, so the
     * gate outlives the visibility resets. {@code setVisible(false)} still matters: it stops the
     * blink timer.</p>
     *
     * <p>Known limitation: right-to-left text flips the caret direction, and
     * {@code StyledText.setCaretLocations} then resets the default caret's image — with RTL
     * guideline text a caret could reappear. Accepted: memory text is LTR in practice.</p>
     */
    static void hideCaret(StyledText detail) {
        var transparent = new ImageData(1, 1, 32, new PaletteData(0xFF0000, 0xFF00, 0xFF));
        transparent.alpha = 0; // forces the ARGB32 surface; without it the image stays opaque RGB24
        var image = new Image(detail.getDisplay(), transparent);
        detail.addDisposeListener(e -> image.dispose());
        detail.getCaret().setImage(image);
        detail.getCaret().setVisible(false);
    }

    /**
     * Writes the visible rows into the table cells. The selection follows the guideline object,
     * not the row position: a previously selected guideline that is still visible stays selected
     * (and shown in the detail); one hidden by the filter deselects the table but keeps its text
     * in the detail until another row is picked; with no selection yet, the first row is
     * selected.
     */
    private static void writeRows(Table table, StyledText detail, List<Row> rows,
            @Nullable WorkspaceGuideline selected) {
        // The visible row count changes with the filter — Table.getItem throws for an index
        // outside [0, itemCount), so resize first.
        table.setItemCount(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            var g = row.guideline();
            var item = table.getItem(i);
            item.setData(g);
            item.setText(SLOT_COLUMN, String.valueOf(row.slot()));
            item.setText(CREATED_COLUMN, g.createdAt());
            // A table cell renders on one line — newlines would show as boxes.
            item.setText(TEXT_COLUMN, g.text().replaceAll("\\r\\n|\\r|\\n", " "));
        }
        if (selected != null) {
            int sel = -1;
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i).guideline() == selected) {
                    sel = i;
                    break;
                }
            }
            if (sel >= 0) {
                table.setSelection(sel);
            } else {
                table.deselectAll();
            }
            return;
        }
        if (!rows.isEmpty()) {
            table.setSelection(0);
            detail.setText(rows.get(0).guideline().text());
        }
    }

    private static boolean matches(Row row, String query) {
        if (query.isEmpty()) {
            return true;
        }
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
