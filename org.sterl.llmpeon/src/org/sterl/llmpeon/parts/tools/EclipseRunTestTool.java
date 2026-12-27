package org.sterl.llmpeon.parts.tools;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.debug.core.DebugPlugin;
import org.eclipse.debug.core.ILaunchConfiguration;
import org.eclipse.debug.core.ILaunchConfigurationType;
import org.eclipse.debug.core.ILaunchConfigurationWorkingCopy;
import org.eclipse.debug.core.ILaunchManager;
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.jdt.core.IType;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.junit.JUnitCore;
import org.eclipse.jdt.junit.TestRunListener;
import org.eclipse.jdt.junit.launcher.JUnitLaunchShortcut;
import org.eclipse.jdt.junit.model.ITestCaseElement;
import org.eclipse.jdt.junit.model.ITestElement.Result;
import org.eclipse.jdt.junit.model.ITestRunSession;
import org.eclipse.jdt.launching.IJavaLaunchConfigurationConstants;
import org.sterl.llmpeon.parts.shared.EclipseUtil;
import org.sterl.llmpeon.parts.tools.test.TestObserver;
import org.sterl.llmpeon.shared.ArgsUtil;
import org.sterl.llmpeon.shared.CallStats;
import org.sterl.llmpeon.shared.StringUtil;
import org.sterl.llmpeon.shared.WaitUtil;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

/**
 * Runs JUnit tests via Eclipse's own launch infrastructure.
 *
 * <p>Uses {@link JUnitLaunchShortcut#createLaunchConfiguration(IJavaElement)} to create launch
 * configurations — this ensures all required attributes (test kind, runner, VM args) are populated
 * correctly by Eclipse's own logic rather than manual attribute setting.</p>
 *
 * <p>For Eclipse plugin projects (PDE nature), the shortcut is configured to use the PDE JUnit
 * launch type ({@code org.eclipse.pde.ui.JunitLaunchConfig}), which starts the OSGi framework and
 * resolves bundles before running tests. Standard Java projects use the JDT type
 * ({@code org.eclipse.jdt.junit.launchconfig}).</p>
 *
 * <p>The tool reuses existing launch configurations when possible, falling back to temporary
 * configs that are cleaned up after the test run.</p>
 */
public class EclipseRunTestTool extends AbstractEclipseTool {

    private static final Duration MAX_TEST_DURATION = Duration.ofMinutes(5);
    private static final long POLL_INTERVAL_MS = 800;

    private static final String PDE_JUNIT_LAUNCH_TYPE = "org.eclipse.pde.ui.JunitLaunchConfig";

    @Tool("Run JUnit tests (auto-detects JUnit 3/4/5/6). For Eclipse plugin projects, usePluginTest=true starts the OSGi framework.")
    public String eclipseRunJavaTests(
            @P(name = "projectName") String projectName,
            @P(description = "fully qualified test class, empty = all tests in project", required = false, name = "testClassName")
            String testClassName,
            @P(description = "how many errors to return - default 5", name = "errorCount", required = false)
            Integer maxErrors,
            @P(description = "force Plug-in Test mode (starts OSGi framework); auto-detected from PDE nature if omitted", name = "usePluginTest", required = false)
            Boolean usePluginTest) {

        ArgsUtil.requireNonBlank(projectName, "projectName");
        if (maxErrors == null) maxErrors = 5;
        var stats = CallStats.start();

        var project = EclipseUtil.findOpenProject(projectName);
        if (project.isEmpty()) {
            throw new IllegalArgumentException(EclipseUtil.projectHint(projectName));
        }

        IJavaProject javaProject = JavaCore.create(project.get());
        if (javaProject == null || !javaProject.exists()) {
            throw new IllegalArgumentException(projectName + " is not a Java project.");
        }

        boolean runAll = testClassName == null || testClassName.isBlank();
        boolean pluginTest = isPluginTest(usePluginTest, project);

        IType testType = null;
        if (!runAll) {
            try {
                testType = javaProject.findType(testClassName);
                if (testType == null || !testType.exists()) {
                    throw new IllegalArgumentException("Test class not found in project '"
                            + projectName + "': " + testClassName
                            + ". Use a file search tool to find the correct class name and project.");
                }
            } catch (IllegalArgumentException e) {
                throw e;
            } catch (Exception e) {
                throw new RuntimeException("Failed to find test class '" + testClassName + "' in project '" + projectName + "': " + e.getMessage(), e);
            }
        }
        IJavaElement launchElement = runAll ? javaProject : testType;

        String launchType = pluginTest ? "Plug-in Test" : "JUnit";
        String description = runAll
                ? "Run all " + launchType + " tests in " + projectName
                : "Run " + launchType + " " + testClassName + " in " + projectName;

        var launchManager = DebugPlugin.getDefault().getLaunchManager();
        ILaunchConfiguration config;

        try {
            // Create shortcut first — it knows the correct type ID (JDT default or PDE override)
            ConfigurableJUnitShortcut shortcut = new ConfigurableJUnitShortcut(
                    pluginTest ? PDE_JUNIT_LAUNCH_TYPE : null);
            String configTypeId = shortcut.typeId();

            ILaunchConfigurationType type = launchManager.getLaunchConfigurationType(configTypeId);
            if (type == null) {
                throw new IllegalStateException("Launch configuration type not found: " + configTypeId
                        + ". Required PDE/JDT JUnit tooling may not be installed.");
            }

            // 1) Try to reuse an existing launch config matching this project/class
            ILaunchConfiguration existing = findExistingConfig(launchManager, type, javaProject, testType, runAll);

            if (existing != null) {
                if (pluginTest) {
                    ILaunchConfigurationWorkingCopy wc = existing.getWorkingCopy();
                    PdeTestLaunchConfig.applyUnattended(wc);
                    config = wc.doSave();
                } else {
                    config = existing;
                }
                onTool(description + " (reusing existing launch config)");
            } else {
                onTool(description);
                // 2) Fall back to Eclipse's own shortcut logic so all required
                //    attributes (incl. PDE bundles/application) are populated correctly
                ILaunchConfigurationWorkingCopy wc = shortcut.createConfig(launchElement);
                // testType is guaranteed resolved above when !runAll (that block throws otherwise).
                String namePrefix = runAll ? javaProject.getElementName()
                        : Objects.requireNonNull(testType).getFullyQualifiedName();
                String uniqueName = launchManager.generateLaunchConfigurationName(namePrefix);
                wc.rename(uniqueName);
                if (pluginTest) {
                    PdeTestLaunchConfig.applyUnattended(wc);
                }
                config = wc.doSave();
            }

            try {
                return runAndCollect(config, description, maxErrors, stats);
            } finally {
                // Don't delete — keep config so it can be reused on next run
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Failed to run tests: " + e.getMessage(), e);
        }
    }

    private boolean isPluginTest(Boolean usePluginTest,
            Optional<IProject> project) {
        boolean hasPdeNature;
        try {
            hasPdeNature = project.get().isNatureEnabled("org.eclipse.pde.PluginNature");
        } catch (Exception e) {
            hasPdeNature = false;
        }
        boolean pluginTest = usePluginTest != null ? usePluginTest : hasPdeNature;
        return pluginTest;
    }

    private ILaunchConfiguration findExistingConfig(ILaunchManager launchManager, ILaunchConfigurationType type,
            IJavaProject javaProject, IType testType, boolean runAll) throws CoreException {
        for (ILaunchConfiguration c : launchManager.getLaunchConfigurations(type)) {
            String cProject = c.getAttribute(IJavaLaunchConfigurationConstants.ATTR_PROJECT_NAME, "");
            if (!javaProject.getElementName().equals(cProject)) continue;

            if (runAll) {
                String container = c.getAttribute("org.eclipse.jdt.junit.CONTAINER", "");
                if (javaProject.getHandleIdentifier().equals(container)) return c;
            } else {
                String mainType = c.getAttribute(IJavaLaunchConfigurationConstants.ATTR_MAIN_TYPE_NAME, "");
                if (testType.getFullyQualifiedName().equals(mainType)) return c;
            }
        }
        return null;
    }

    private String runAndCollect(ILaunchConfiguration config, String launchName, int maxErrors, CallStats stats) throws Exception {
        final var listener = new TestObserver(config);

        JUnitCore.addTestRunListener(listener);
        try {
            config.launch(ILaunchManager.RUN_MODE, getProgressMonitor());

            boolean completed = WaitUtil.awaitCondition(listener::getFinished, MAX_TEST_DURATION, POLL_INTERVAL_MS);
            if (!completed) {
                return timeoutReport(listener.getTestCount(), listener.getFailures().size(), stats);
            }

            String result = formatResults(listener, maxErrors, stats);
            onTool("Reading test results of " + launchName + " " + stats.suffix() + " " + StringUtil.charsSuffix(result));
            return result;
        } finally {
            JUnitCore.removeTestRunListener(listener);
        }
    }

    /**
     * Subclass of {@link JUnitLaunchShortcut} that allows specifying the launch configuration type
     * at runtime. Only overrides {@link JUnitLaunchShortcut#getLaunchConfigurationTypeId()} when
     * a PDE type ID is needed; otherwise the superclass default (JDT) kicks in.
     * This avoids hardcoding the JDT type ID, which tracks Eclipse releases automatically.
     */
    private static class ConfigurableJUnitShortcut extends JUnitLaunchShortcut {
        private final String overrideTypeId; // null = use JDT default from superclass

        ConfigurableJUnitShortcut(String overrideTypeId) {
            this.overrideTypeId = overrideTypeId;
        }

        @Override
        protected String getLaunchConfigurationTypeId() {
            return overrideTypeId != null ? overrideTypeId : super.getLaunchConfigurationTypeId();
        }

        /** Exposes the type ID for launch config type lookup before config creation. */
        String typeId() {
            return getLaunchConfigurationTypeId();
        }

        ILaunchConfigurationWorkingCopy createConfig(IJavaElement element) throws CoreException {
            return super.createLaunchConfiguration(element);
        }
    }

    // -- formatting helpers --

    // public (not package-private) so the PDE test bundle can reach it — separate OSGi classloader.
    public static String formatResults(TestObserver listener, 
            int maxErrors, CallStats stats) {
        var sb = new StringBuilder();
        var ln = System.lineSeparator();

        sb.append(stats.suffix() + ln);
        sb.append(listener.formatResults(maxErrors));
        return sb.toString();
    }

    public static String timeoutReport(int testsRan, int failuresSoFar, CallStats stats) {
        return stats.suffix() + System.lineSeparator()
                + "Test run timed out after " + stats.duration() + ". " + testsRan + " tests ran, "
                + failuresSoFar + " failures so far.";
    }
}
