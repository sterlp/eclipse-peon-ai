package org.sterl.llmpeon.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assume.assumeTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.Status;
import org.junit.After;
import org.junit.Test;
import org.sterl.llmpeon.parts.shared.IoUtils;
import org.sterl.llmpeon.parts.shared.JdtUtil;
import org.sterl.llmpeon.parts.tools.PlanFileView;
import org.sterl.llmpeon.plan.PlanFiles;

public class PlanFileViewTest extends AbstractIntegrationTest {
    @After
    public void releasePlanView() throws Exception {
        deletePlanDir();
    }

    @Test
    public void archiveAlwaysReleasesTheReference() throws Exception {
        var archived = new ArrayList<String>();
        var listener = new org.sterl.llmpeon.parts.ai.component.PlanWorkspaceListener(() -> null,
                file -> {}, () -> archived.add("released"), new PlanFileView(),
                () -> org.sterl.llmpeon.shared.AiMonitor.NULL_MONITOR);
        listener.archived();
        assertEquals(List.of("released"), archived);
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        var closed = closedProjectWithPlan("aaa_closed_archive", "# closed plan\n");
        try {
            listener = new org.sterl.llmpeon.parts.ai.component.PlanWorkspaceListener(() -> closed,
                    file -> {}, () -> archived.add("released"), new PlanFileView((resource, depth, monitor) -> {
                        throw new AssertionError("closed project must not be refreshed");
                    }), () -> org.sterl.llmpeon.shared.AiMonitor.NULL_MONITOR);
            listener.archived();
            assertEquals(List.of("released", "released"), archived);
        } finally {
            closed.delete(true, true, new NullProgressMonitor());
        }
    }

    // UC-PT-2a
    @Test
    public void listenerReportsRefreshFailureToTheToolMonitor() {
        var problems = new ArrayList<String>();
        var monitor = new org.sterl.llmpeon.shared.AiMonitor() {
            @Override public void onChatResponse(org.sterl.llmpeon.tool.model.SimpleMessage message) {}
            @Override public void onProblem(String message) { problems.add(message); }
        };
        var listener = new org.sterl.llmpeon.parts.ai.component.PlanWorkspaceListener(() -> project,
                file -> {}, () -> {}, new PlanFileView((resource, depth, progress) -> {
                    throw new CoreException(new Status(IStatus.ERROR, "test", "refresh blocked"));
                }), () -> monitor);
        listener.saved();
        assertEquals(1, problems.size());
        assertContains(problems.get(0), "refresh blocked");
        listener.onProblem("closed project");
        assertEquals("closed project", problems.get(1));
    }

    // UC-PT-2a
    @Test
    public void queryPathsFailHonestOnRefreshError() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        deletePlanDir();
        var problems = new ArrayList<String>();
        var view = new PlanFileView((resource, depth, monitor) -> {
            throw new CoreException(new Status(IStatus.ERROR, "test", "refresh blocked"));
        });
        assertNull("a failed refresh must not claim a plan", view.visible(project, null, problems::add));
        assertEquals(problems.toString(), 1, problems.size());
        assertContains(problems.get(0), "/" + PeonTestFixture.PROJECT_NAME + "/" + PlanFiles.ACTIVE_PLAN);
        assertContains(problems.get(0), "refresh blocked");
        assertNull(view.visible(project, null, problems::add));
        assertEquals(problems.toString(), 2, problems.size());
        assertContains(problems.get(1), "refresh blocked");
    }

    // UC-PT-2a
    @Test
    public void queryPathRefreshesOnlyThePlanFileDepthZero() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        deletePlanDir();
        givenDiskWrittenPlan("# disk written plan\n");
        var refreshed = new ArrayList<String>();
        var view = new PlanFileView((resource, depth, monitor) -> {
            resource.refreshLocal(depth, monitor);
            refreshed.add(JdtUtil.pathOf(resource) + " depth=" + depth);
        });
        var problems = new ArrayList<String>();
        assertContains(IoUtils.readString(view.visible(project, null, problems::add)), "disk written plan");
        assertNotNull(view.visible(project, null, problems::add));
        var planOnly = "/" + PeonTestFixture.PROJECT_NAME + "/" + PlanFiles.ACTIVE_PLAN
                + " depth=" + IResource.DEPTH_ZERO;
        assertEquals(List.of(planOnly, planOnly), refreshed);
    }

    // UC-PT-6
    @Test
    public void planQueryNeverOpensTheProject() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        var phantom = phantomHandle("phantom_plan_project");
        var problems = new ArrayList<String>();
        var view = new PlanFileView();
        assertNull("a phantom must never claim a plan", view.visible(phantom, null, problems::add));
        assertNull("a phantom must never hand out a plan file", view.visible(phantom, null, problems::add));
        view = new PlanFileView((resource, depth, monitor) -> {
            throw new CoreException(new Status(IStatus.ERROR, "test", "refresh blocked"));
        });
        assertNull("a failed refresh must not claim a plan", view.visible(phantom, null, problems::add));
        assertEquals(problems.toString(), 1, problems.size());
        assertContains(problems.get(0), "/phantom_plan_project/" + PlanFiles.ACTIVE_PLAN);
        assertContains(problems.get(0), "refresh blocked");
    }

    // UC-PT-8
    @Test
    public void closedProjectIsNamedByTheQuery() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        var closed = closedProjectWithPlan("aaa_closed_query", "# closed plan\n");
        var problems = new ArrayList<String>();
        try {
            var view = new PlanFileView();
            assertNull("a closed project must not claim a plan", view.visible(closed, null, problems::add));
            assertEquals(problems.toString(), 1, problems.size());
            assertContains(problems.get(0), "aaa_closed_query");
            assertContains(problems.get(0), "closed");
            assertNull("a closed project must not hand out a plan file", view.visible(closed, null, problems::add));
            assertEquals(problems.toString(), 2, problems.size());
            for (var problem : problems) {
                assertContains(problem, "aaa_closed_query");
                assertContains(problem, "closed");
            }
            assertFalse("the query must not open the project", closed.isOpen());
        } finally {
            deleteProject(closed);
        }
    }

    // UC-PT-8
    @Test
    public void phantomHandleStaysSilentInTheQuery() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        var phantom = phantomHandle("phantom_query_silent");
        var problems = new ArrayList<String>();
        var view = new PlanFileView();
        assertNull("a phantom must never claim a plan", view.visible(phantom, null, problems::add));
        assertNull("a phantom must never hand out a plan file", view.visible(phantom, null, problems::add));
        assertEquals(problems.toString(), 0, problems.size());
    }

    private static IProject closedProjectWithPlan(String name, String planContent) throws CoreException {
        var p = ResourcesPlugin.getWorkspace().getRoot().getProject(name);
        if (p.exists()) p.delete(true, true, new NullProgressMonitor());
        p.create(new NullProgressMonitor());
        p.open(new NullProgressMonitor());
        IoUtils.writeProjectFile(p, PlanFiles.ACTIVE_PLAN, planContent, new NullProgressMonitor());
        p.close(new NullProgressMonitor());
        assumeTrue("fixture needs a closed but existing project", p.exists() && !p.isOpen());
        return p;
    }

    private static void deleteProject(IProject p) throws CoreException {
        if (!p.exists()) return;
        p.open(new NullProgressMonitor());
        p.delete(true, true, new NullProgressMonitor());
    }

    private static IProject phantomHandle(String name) {
        var phantom = ResourcesPlugin.getWorkspace().getRoot().getProject(name);
        assertFalse("fixture must be a phantom handle without a project", phantom.exists());
        return phantom;
    }

    private static Path givenDiskWrittenPlan(String content) throws Exception {
        Path plan = PeonTestFixture.dir().toPath().resolve(PlanFiles.ACTIVE_PLAN);
        Files.createDirectories(plan.getParent());
        Files.writeString(plan, content, StandardCharsets.UTF_8);
        assertFalse("fixture must leave the workspace tree stale, otherwise the refresh is not proven here",
                project.getFile(PlanFiles.ACTIVE_PLAN).exists());
        return plan;
    }

    private static void deletePlanDir() throws Exception {
        var folder = project.getFolder(PlanFiles.PLAN_DIR);
        if (folder.exists()) folder.delete(IResource.FORCE, new NullProgressMonitor());
        Path dir = PeonTestFixture.dir().toPath().resolve(PlanFiles.PLAN_DIR);
        if (!Files.exists(dir)) return;
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
        }
    }
}
