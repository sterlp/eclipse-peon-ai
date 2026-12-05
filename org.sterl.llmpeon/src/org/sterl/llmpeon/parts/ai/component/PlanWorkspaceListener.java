package org.sterl.llmpeon.parts.ai.component;

import java.util.function.Consumer;
import java.util.function.Supplier;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.Platform;
import org.sterl.llmpeon.parts.tools.PlanFileView;
import org.sterl.llmpeon.plan.PlanListener;
import org.sterl.llmpeon.shared.AiMonitor;

public class PlanWorkspaceListener implements PlanListener {
    private final Supplier<IProject> projectRef;
    private final Consumer<IFile> onSaved;
    private final Runnable onArchived;
    private final PlanFileView view;
    private final Supplier<AiMonitor> monitor;

    public PlanWorkspaceListener(Supplier<IProject> projectRef, Consumer<IFile> onSaved, Runnable onArchived,
            PlanFileView view, Supplier<AiMonitor> monitor) {
        this.projectRef = projectRef;
        this.onSaved = onSaved;
        this.onArchived = onArchived;
        this.view = view;
        this.monitor = monitor;
    }

    @Override
    public void saved() {
        notifyWorkspace(project -> {
            var plan = view.visible(project, null, this::onProblem);
            if (plan != null) onSaved.accept(plan);
        });
    }

    @Override
    public void archived() {
        try {
            notifyWorkspace(project -> {
                if (project != null && project.isOpen()) view.refreshDir(project, null);
            });
        } finally {
            try {
                onArchived.run();
            } catch (Exception e) {
                reportFailure(e);
            }
        }
    }

    private void notifyWorkspace(WorkspaceAction action) {
        try {
            action.run(projectRef.get());
        } catch (Exception e) {
            reportFailure(e);
        }
    }

    public void onProblem(String message) {
        var current = monitor.get();
        if (current == AiMonitor.NULL_MONITOR) Platform.getLog(getClass()).warn(message);
        else current.onProblem(message);
    }

    private void reportFailure(Exception e) {
        Platform.getLog(getClass()).error("Plan workspace notification failed", e);
        onProblem("Plan workspace notification failed: " + e.getMessage());
    }

    @FunctionalInterface
    private interface WorkspaceAction {
        void run(IProject project) throws Exception;
    }
}
