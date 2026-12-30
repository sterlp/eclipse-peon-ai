package org.sterl.llmpeon.parts.toolbar;

import org.eclipse.e4.core.di.annotations.Execute;
import org.eclipse.e4.core.di.annotations.Optional;
import org.eclipse.e4.ui.model.application.ui.basic.MPart;
import org.eclipse.e4.ui.workbench.modeling.EPartService;
import org.sterl.llmpeon.parts.AIChatView;

import jakarta.inject.Inject;

/**
 * The toolbar command for a new chat tab. All it does is name the action and hand the view over —
 * the lookup of the rendered view is {@link ChatViewRoute}'s. Opening a tab stays the pane's job
 * (lane number, registration, title), R-TABS-10,
 * org.sterl.llmpeon/docs/tabs/chat-tabs.md.
 */
public class NewChatTabHandler {

    @Inject
    private EPartService partService;

    @Execute
    public void execute(@Optional MPart part) {
        ChatViewRoute.run(partService, part, "New chat tab action", AIChatView::addNewChatTab);
    }
}
