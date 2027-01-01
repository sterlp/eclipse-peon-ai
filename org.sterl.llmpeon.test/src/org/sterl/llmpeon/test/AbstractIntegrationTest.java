package org.sterl.llmpeon.test;

import static org.junit.Assume.assumeTrue;

import java.io.File;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IProjectDescription;
import org.eclipse.core.resources.IWorkspace;
import org.eclipse.core.resources.IncrementalProjectBuilder;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IPath;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.jdt.core.IClasspathEntry;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.internal.launching.StandardVMType;
import org.eclipse.jdt.launching.IVMInstall;
import org.eclipse.jdt.launching.IVMInstallType;
import org.eclipse.jdt.launching.JavaRuntime;
import org.junit.After;
import org.junit.BeforeClass;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.parts.tools.EclipseWorkspaceWriteFileTool;
import org.sterl.llmpeon.tool.SmartTool;
import org.sterl.llmpeon.tool.ToolLoopRequest;
import org.sterl.llmpeon.tool.ToolService;

import dev.langchain4j.agent.tool.ToolExecutionRequest;

/**
 * Base for integration tests that require an Eclipse workspace.
 * Extends AbstractUnitTest and adds workspace import + Eclipse file helpers.
 */
public abstract class AbstractIntegrationTest extends AbstractUnitTest {

    protected static IProject project;

    /** The refusal {@code eclipseDeleteResource} answers for an entry that is not there. */
    private static final String MISSING_ENTRY = "Cannot delete unknown resource in eclipse";

    private final EclipseWorkspaceWriteFileTool writeTool = new EclipseWorkspaceWriteFileTool();
    private final Set<String> toDelete = new HashSet<>();

    @Override
    @After
    public void after() {
        super.after();

        writeTool.setCurrentProject(project);
        toDelete.forEach(this::deleteIgnoringGone);
        toDelete.clear();
    }

    protected void eclipseWriteFile(String file, String content) {
        writeTool.setCurrentProject(project);
        writeTool.eclipseWriteFile(file, content);
        toDelete.add(file);
    }

    protected void eclipseDeleteResource(String file) {
        writeTool.setCurrentProject(project);
        deleteIgnoringGone(file);
        toDelete.remove(file);
    }

    /**
     * Cleanup runs through the real tool, and since R-WN-6 that tool refuses an entry that is not there —
     * a test that deleted its own file already reached the state cleanup wanted, so this is not a failure.
     * Only that refusal is ignored: any other refusal (a write-path rejection, a failed resolve) is a real
     * defect of the run and surfaces instead of being logged as cleanup noise.
     */
    private void deleteIgnoringGone(String file) {
        try {
            writeTool.eclipseDeleteResource(file);
        } catch (IllegalArgumentException alreadyGone) {
            if (alreadyGone.getMessage() == null || !alreadyGone.getMessage().contains(MISSING_ENTRY))
                throw alreadyGone;
            System.out.println("cleanup: " + file + " was not there — " + alreadyGone.getMessage());
        }
    }

    /**
     * Runs a tool the way the model's own executor does and returns the text the model reads. The only
     * honest observation point for a result wording: a {@code void} {@code @Tool} method answers with the
     * bare {@code AbstractTool.SUCCESS} here and with nothing in the Java call.
     */
    protected static String modelAnswer(SmartTool tool, String toolName, String argumentsJson) {
        var service = new ToolService(false);
        service.addTool(tool);
        var request = ToolExecutionRequest.builder()
                .name(toolName)
                .arguments(argumentsJson)
                .build();
        return service.execute(request, ToolLoopRequest.builder()
                .memory(new ThreadSafeMemory())
                .chatModel(new ConfiguredChatModel(LlmConfig.newOpenAi("foo")))
                .build()).text();
    }

    @BeforeClass
    public static void importProjectIntoWorkspace() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        File dir = PeonTestFixture.dir();
        try {
            importProject(dir);
        } catch (CoreException e) {
            throw new IllegalStateException(
                    "failed to import test fixture " + dir + ": " + e.getMessage(), e);
        }
    }

    protected static void importProject(File projectDir) throws Exception {
        final var waiter = new CompletableFuture<Void>();

        IWorkspace workspace = ResourcesPlugin.getWorkspace();
        IProjectDescription desc = workspace.loadProjectDescription(
                IPath.fromOSString(new File(projectDir, ".project").getAbsolutePath()));

        desc.setLocation(IPath.fromOSString(projectDir.getAbsolutePath()));

        project = workspace.getRoot().getProject(desc.getName());
        workspace.run(monitor -> {
            try {
                if (project.exists()) {
                    project.delete(false, true, monitor);
                }
                project.create(desc, monitor);
                project.open(monitor);
                
                var javaProject = JavaCore.create(project);
                var entries = javaProject.getRawClasspath();
                var javaContainer = JavaCore.newContainerEntry(jrePath());
                for (int i = 0; i < entries.length; i++) {
                    if (entries[i].getEntryKind() == IClasspathEntry.CPE_CONTAINER
                            && entries[i].getPath().segment(0).equals(JavaRuntime.JRE_CONTAINER)) {
                        entries[i] = javaContainer;
                    }
                }
                javaProject.setRawClasspath(entries, null);
                
                project.build(IncrementalProjectBuilder.FULL_BUILD, new NullProgressMonitor());
                waiter.complete(null);
            } catch (Exception e) {
                waiter.completeExceptionally(e);
            }
        }, new NullProgressMonitor());

        waiter.get(10, TimeUnit.SECONDS);
    }
    
    protected static IPath jrePath() {
        IVMInstall vm = JavaRuntime.getDefaultVMInstall();
        if (vm == null) {
            IVMInstallType type = JavaRuntime.getVMInstallType(StandardVMType.ID_STANDARD_VM_TYPE);
            vm = type.createVMInstall("test-jdk");
            vm.setName("test-jdk");
            vm.setInstallLocation(new File(System.getProperty("java.home")));
        }
        return JavaRuntime.newJREContainerPath(vm);
    }

    protected static boolean isWorkspaceAvailable() {
        try {
            var w = ResourcesPlugin.getWorkspace();
            for (IProject p : w.getRoot().getProjects()) p.open(new NullProgressMonitor());
            return true;
        } catch (IllegalStateException | CoreException e) {
            System.err.println(e.getMessage());
            return false;
        }
    }
}
