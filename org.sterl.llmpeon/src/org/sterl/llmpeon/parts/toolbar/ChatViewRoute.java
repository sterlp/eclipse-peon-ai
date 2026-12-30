package org.sterl.llmpeon.parts.toolbar;

import java.util.function.Consumer;

import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.Platform;
import org.eclipse.e4.ui.model.application.ui.basic.MPart;
import org.eclipse.e4.ui.workbench.modeling.EPartService;
import org.sterl.llmpeon.parts.AIChatView;

import jakarta.annotation.Nullable;

/**
 * The ONE route from a view-toolbar command to the chat view that is rendered right now.
 *
 * <p>A handler is created once at startup, not per view, so it must not hold the view; the model
 * injects the part where the command was contributed and that is empty when the command is invoked
 * another way (binding, palette) — hence the fallback to the active part. Logging names the action,
 * so a warning says which button was clicked with no chat view open.</p>
 */
final class ChatViewRoute {

    private static final ILog LOG = Platform.getLog(ChatViewRoute.class);

    private ChatViewRoute() {
    }

    static void run(EPartService partService, @Nullable MPart injectedPart, String action,
            Consumer<AIChatView> call) {
        MPart target = injectedPart != null ? injectedPart : partService.getActivePart();
        if (target != null && target.getObject() instanceof AIChatView view) {
            call.accept(view);
        } else {
            LOG.warn(action + " invoked without a rendered AI chat view");
        }
    }
}
