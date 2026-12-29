package org.sterl.llmpeon.parts.toolbar;

import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.Platform;
import org.eclipse.e4.core.di.annotations.Execute;
import org.eclipse.e4.core.di.annotations.Optional;
import org.eclipse.e4.ui.model.application.ui.basic.MPart;
import org.eclipse.e4.ui.workbench.modeling.EPartService;
import org.sterl.llmpeon.parts.AIChatView;

import jakarta.inject.Inject;

/**
 * Created once at startup, not per view — so it cannot hold a reference to the chat view and
 * looks up the currently active one at click time. The view owns the AI service and the parent
 * shell, so this only routes to {@link AIChatView#openAgentMemoryDialog()}.
 */
public class AgentMemoryHandler {

    private static final ILog LOG = Platform.getLog(AgentMemoryHandler.class);

    @Inject
    private EPartService partService;

    @Execute
    public void execute(@Optional MPart part) {
        MPart target = part != null ? part : partService.getActivePart();
        if (target != null && target.getObject() instanceof AIChatView view) {
            view.openAgentMemoryDialog();
        } else {
            LOG.warn("Agent memory action invoked without a rendered AI chat view");
        }
    }
}
