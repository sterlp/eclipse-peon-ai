package org.sterl.llmpeon.parts.tools;

import java.util.function.Consumer;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IProgressMonitor;
import org.sterl.llmpeon.parts.shared.JdtUtil;
import org.sterl.llmpeon.plan.PlanFiles;

/**
 * Workspace view of the disk-owned plan for turn context and plan notifications.
 * Refresh failures are reported as no visible plan, never as a half-activated agent.
 */
public class PlanFileView {

    /** Seam for the workspace refresh; production is {@code IResource::refreshLocal}. */
    @FunctionalInterface
    public interface Refresh {
        void apply(IResource resource, int depth, IProgressMonitor monitor) throws CoreException;
    }

    private final Refresh refresh;

    public PlanFileView() {
        this(IResource::refreshLocal);
    }

    public PlanFileView(Refresh refresh) {
        this.refresh = refresh;
    }

    /**
     * The plan file as the workspace currently sees it, or {@code null} when there is none.
     * <p>
     * DEPTH_ZERO on the file itself: the query paths run on every turn and on every agent change, a
     * folder refresh would re-read the whole plan dir (archives included) for one exists().
     * <p>
     * A {@link CoreException} is reported to {@code problem} with path and cause and answered with
     * {@code null} — an honest "no plan", never a silent one. A user Stop is not covered by that:
     * {@code OperationCanceledException} is a RuntimeException and runs through untouched (R-PT-1).
     * <p>
     * R-PT-8: a bound but closed project shows no plan without {@code open()} — it is named via
     * {@code problem}, never silently denied. A phantom (no resource behind the handle) stays silent.
     */
    public IFile visible(IProject project, IProgressMonitor monitor, Consumer<String> problem) {
        if (project == null) return null;
        // exists() before isOpen(): the API answers isOpen() == false for a phantom too, and that
        // one must stay silent (R-PT-2a) — reporting it as "closed" would be a false positive.
        if (project.exists() && !project.isOpen()) {
            problem.accept("Project '" + project.getName() + "' is closed — reporting no plan");
            return null;
        }
        var plan = project.getFile(PlanFiles.ACTIVE_PLAN);
        try {
            refresh.apply(plan, IResource.DEPTH_ZERO, IProgressMonitor.nullSafe(monitor));
        } catch (CoreException e) {
            problem.accept("Plan refresh failed for " + JdtUtil.pathOf(plan) + " " + e.getMessage()
                    + " — reporting no plan");
            return null;
        }
        return plan.exists() ? plan : null;
    }

    /**
     * Synchronizes the plan directory after an archive; the listener reports refresh failures.
     */
    public void refreshDir(IProject project, IProgressMonitor monitor) throws CoreException {
        refresh.apply(project.getFolder(PlanFiles.PLAN_DIR), IResource.DEPTH_INFINITE,
                IProgressMonitor.nullSafe(monitor));
    }
}
