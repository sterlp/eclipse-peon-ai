package org.sterl.llmpeon.parts.tab;

import java.nio.file.Path;

import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.widgets.Composite;

import jakarta.annotation.Nullable;

/**
 * One chat tab (issue #190, R-LANE-5): its lane number, the tab item and the panel.
 *
 * <p>The lane number is assigned smallest-free at open time and never changes — it is the
 * lane's address for messages and the key of its history dir {@code state/lanes/<n>}. The tab
 * title is the display label (default {@code #<n>}, persisted in the lane dir); renaming changes
 * the label only, never the number.</p>
 *
 * <p>Lane 1 is the legacy tab: its {@code stateDir} is {@code null} because its history lives in
 * the workspace state ROOT — a dir that can never be deleted, which keeps number 1 reserved.</p>
 */
class ChatTab {

    final int laneNumber;
    final Composite composite;
    final ChatSessionPanel panel;
    /** {@code null} = legacy lane (#1) — history dir is the workspace state root. */
    final @Nullable Path stateDir;

    /** Set by the pane right after creation — the tab item is not known at construction. */
    CTabItem item;

    ChatTab(int laneNumber, Composite composite, ChatSessionPanel panel, @Nullable Path stateDir) {
        this.laneNumber = laneNumber;
        this.composite = composite;
        this.panel = panel;
        this.stateDir = stateDir;
    }
}