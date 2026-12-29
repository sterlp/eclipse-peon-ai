package org.sterl.llmpeon.parts.widget;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.Platform;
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
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.Text;
import org.jspecify.annotations.Nullable;
import org.sterl.llmpeon.parts.shared.ImageUtil;
import org.sterl.llmpeon.shared.WorkspaceGuideline;

public class AgentMemoryDialog extends Dialog {

    private static final ILog LOG = Platform.getLog(AgentMemoryDialog.class);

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
    private static final String NO_MEMORY_STORED = "no memory stored";
    private static final int FORGET_ID = IDialogConstants.CLIENT_ID + 1;
    private static final String FORGET_TOOLTIP = "Forget this guideline";

    private final Supplier<List<WorkspaceGuideline>> read;
    private final IntConsumer forget;
    private Content content;
    private Button forgetButton;

    /**
     * The dialog is handed exactly two operations — read the guidelines, forget a 1-based slot — and
     * owns neither a copy of them nor a {@code @Tool} method (R-AMD-1). Public so tests can
     * {@code create()} it without a modal loop; production enters through {@link #open}.
     */
    public AgentMemoryDialog(Shell parentShell, Supplier<List<WorkspaceGuideline>> read,
            IntConsumer forget) {
        super(parentShell);
        this.read = read;
        this.forget = forget;
        setShellStyle(getShellStyle() | SWT.RESIZE);
    }

    public static void open(Shell shell, Supplier<List<WorkspaceGuideline>> read, IntConsumer forget) {
        new AgentMemoryDialog(shell, read, forget).open();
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
        content = createContent(area, read, forget);
        focusTableInitially(content.composite());
        return content.composite();
    }

    @Override
    protected void createButtonsForButtonBar(Composite parent) {
        // the dialog's only write action, left of OK: one click, no confirmation, no undo
        forgetButton = createButton(parent, FORGET_ID, " ", false);
        forgetButton.setImage(ImageUtil.loadImage(forgetButton, ImageUtil.CLEAR));
        forgetButton.setToolTipText(FORGET_TOOLTIP);
        content.onSelectionChange(this::updateForgetEnablement);
        updateForgetEnablement();
        createButton(parent, IDialogConstants.OK_ID, IDialogConstants.OK_LABEL, true);
    }

    /** The enablement rule lives here only: nothing can be forgotten that nothing points at. */
    private void updateForgetEnablement() {
        if (forgetButton == null || forgetButton.isDisposed()) {
            return;
        }
        forgetButton.setEnabled(content.selectedSlot() >= 0);
    }

    @Override
    protected void buttonPressed(int buttonId) {
        if (buttonId == FORGET_ID) {
            content.forgetSelected();
            return;
        }
        super.buttonPressed(buttonId);
    }

    /**
     * Public seam for tests: {@code composite().getChildren()[0]} is the {@link SashForm} whose
     * children are {@code [0]} the top pane (filter field + table) and {@code [1]} the detail text.
     */
    public static Content createContent(Composite parent,
            Supplier<List<WorkspaceGuideline>> read, IntConsumer forget) {
        return new Content(parent, read, forget);
    }

    private record Row(int slot, WorkspaceGuideline guideline) {
    }

    /**
     * The visible rows, the filter, the sort state and the selection — reached through the two
     * operations of the dialog, so the store stays the only owner of the guidelines. Selection
     * follows the guideline object, never a row position. Every method runs on the UI thread that
     * built the widgets.
     */
    public static final class Content {

        private final Composite composite;
        private final Table table;
        private final StyledText detail;
        private final Text filter;
        private final Supplier<List<WorkspaceGuideline>> read;
        private final IntConsumer forget;

        private final List<Row> rows = new ArrayList<>();
        private List<Row> visible = List.of();
        private @Nullable WorkspaceGuideline selected;
        private @Nullable Runnable selectionChange;

        private Content(Composite parent, Supplier<List<WorkspaceGuideline>> read, IntConsumer forget) {
            this.read = read;
            this.forget = forget;

            composite = new Composite(parent, SWT.NONE);
            composite.setLayout(new GridLayout(1, false));
            composite.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));

            var sash = new SashForm(composite, SWT.VERTICAL);
            sash.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));

            var topPane = new Composite(sash, SWT.NONE);
            topPane.setLayout(new GridLayout(1, false));

            // GTK3: plain SWT.SEARCH removes the native icons — ICON_SEARCH/ICON_CANCEL must be passed explicitly.
            filter = new Text(topPane,
                    SWT.SINGLE | SWT.BORDER | SWT.SEARCH | SWT.ICON_CANCEL | SWT.ICON_SEARCH);
            filter.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
            filter.setMessage(FILTER_MESSAGE);

            table = new Table(topPane, SWT.SINGLE | SWT.FULL_SELECTION | SWT.BORDER);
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
            detail = new StyledText(sash, SWT.WRAP | SWT.V_SCROLL | SWT.MULTI | SWT.READ_ONLY);
            hideCaret(detail);

            filter.addModifyListener(e -> refresh());

            // The table itself holds the sort state: clicking the sorted column reverses it
            var sortListener = SelectionListener.widgetSelectedAdapter(e -> {
                var column = (TableColumn) e.widget;
                boolean ascending = table.getSortColumn() != column || table.getSortDirection() != SWT.UP;
                // Report the sort to SWT so the platform paints the arrow on the header
                table.setSortColumn(column);
                table.setSortDirection(ascending ? SWT.UP : SWT.DOWN);
                rows.sort(rowComparator(table.indexOf(column), ascending));
                refresh();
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
                    selected = g;
                    showDetail(detail, g.text());
                    fireSelectionChange();
                }
            });

            rebuildRows();
            refresh();
        }

        public Composite composite() {
            return composite;
        }

        /**
         * The slot of the row the table points at, {@code -1} while nothing is selected — which
         * includes a selection the current filter hides: then nothing is pointed at.
         */
        public int selectedSlot() {
            int sel = table.getSelectionIndex();
            return sel >= 0 && sel < visible.size() ? visible.get(sel).slot() : -1;
        }

        /** The listener that follows every selection change — the button bar's enablement. */
        public void onSelectionChange(Runnable listener) {
            selectionChange = listener;
        }

        /**
         * Forgets the selected guideline through the store, then rebuilds from the store — never
         * from a copy, so a chat-side change or a second dialog cannot resurrect it. Filter and sort
         * survive; the guideline that now sits at the deleted position becomes the selection, or the
         * new last row when the last one went.
         */
        public void forgetSelected() {
            int slot = selectedSlot();
            if (slot < 0) {
                return;
            }
            int position = table.getSelectionIndex();
            try {
                forget.accept(slot);
            } catch (RuntimeException writeFailed) {
                // R-AMD-1: a refused write forgets nothing. Logged once here, without the guideline's
                // content, and not rethrown — the dialog stays open on the list it already showed
                LOG.error("could not forget guideline slot " + slot, writeFailed);
                return;
            }
            rebuildRows();
            reapplySort();
            var after = visibleRows();
            selected = after.isEmpty() ? null
                    : after.get(Math.min(position, after.size() - 1)).guideline();
            refresh();
        }

        /** The slots come from the store, positionally — the numbering the agents see next turn. */
        private void rebuildRows() {
            var guidelines = read.get();
            rows.clear();
            for (int i = 0; i < guidelines.size(); i++) {
                rows.add(new Row(i + 1, guidelines.get(i)));
            }
        }

        private List<Row> visibleRows() {
            String query = filter.getText();
            return rows.stream().filter(row -> matches(row, query)).toList();
        }

        /** The rows are freshly read after a forget — put the table's current sort order back on them. */
        private void reapplySort() {
            var column = table.getSortColumn();
            if (column == null || column.isDisposed()) {
                return;
            }
            rows.sort(rowComparator(table.indexOf(column), table.getSortDirection() != SWT.DOWN));
        }

        private void refresh() {
            var shown = visibleRows();
            visible = shown;
            if (rows.isEmpty()) {
                // the one place the empty state is written, so the last forget takes the same path
                writeRows(table, detail, shown, null);
                detail.setText(NO_MEMORY_STORED);
                fireSelectionChange();
                return;
            }
            if (selected == null && !shown.isEmpty()) {
                // a programmatic setSelection fires no SWT.Selection event, so the listener cannot
                // pin the first visible guideline — do it here
                selected = shown.get(0).guideline();
            }
            writeRows(table, detail, shown, selected);
            fireSelectionChange();
        }

        private void fireSelectionChange() {
            if (selectionChange != null) {
                selectionChange.run();
            }
        }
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
     * The image stays the dialog's to free, and the caret must hand it back before that happens
     * (R-AMD-2, org.sterl.llmpeon/docs/agent-memory-dialog.md).
     */
    private static void hideCaret(StyledText detail) {
        var transparent = new ImageData(1, 1, 32, new PaletteData(0xFF0000, 0xFF00, 0xFF));
        transparent.alpha = 0; // forces the ARGB32 surface; without it the image stays opaque RGB24
        var image = new Image(detail.getDisplay(), transparent);
        var caret = detail.getCaret();
        // SWT releases the caret only after this listener and cocoa paints it through image.handle,
        // so a caret still pointing at the freed image crashes the workbench on close. Detaching it
        // with detail.setCaret(null) would not help: Caret.releaseParent() does that itself and
        // never hands the image back.
        detail.addDisposeListener(e -> {
            caret.setImage(null);
            image.dispose();
        });
        caret.setImage(image);
        caret.setVisible(false);
    }

    /**
     * Writes the visible rows into the table cells. The selection follows the guideline object,
     * not the row position: the selected guideline stays selected when it is still visible (its
     * text shows in the detail); when nothing is selected — hidden by the filter or forgotten — the
     * table deselects and the detail is empty.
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
            // Nothing points at a row: forgetting the only visible one under an active filter lands
            // here while the store still holds guidelines, and a detail still showing the forgotten
            // text would be a lie. ("no memory stored" is written by refresh(), not here.)
            table.deselectAll();
            showDetail(detail, "");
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
}
