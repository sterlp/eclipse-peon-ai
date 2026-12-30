package org.sterl.llmpeon.parts.toolbar;

import org.eclipse.e4.core.di.annotations.Execute;
import org.eclipse.e4.core.di.annotations.Optional;
import org.eclipse.e4.ui.model.application.ui.basic.MPart;
import org.eclipse.e4.ui.workbench.modeling.EPartService;
import org.sterl.llmpeon.parts.AIChatView;

import jakarta.inject.Inject;

/**
 * The toolbar command for the agent memory dialog. All it does is name the action and hand the view
 * over — the lookup of the rendered view is {@link ChatViewRoute}'s (R-AMD-3,
 * org.sterl.llmpeon/docs/agent-memory-dialog.md).
 */
public class AgentMemoryHandler {

    @Inject
    private EPartService partService;

    @Execute
    public void execute(@Optional MPart part) {
        ChatViewRoute.run(partService, part, "Agent memory action",
                AIChatView::openAgentMemoryDialog);
    }
}
