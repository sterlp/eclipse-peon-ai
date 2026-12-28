package org.sterl.llmpeon.parts.tools.test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.core.runtime.CoreException;
import org.eclipse.debug.core.ILaunchConfiguration;
import org.eclipse.jdt.junit.TestRunListener;
import org.eclipse.jdt.junit.model.ITestCaseElement;
import org.eclipse.jdt.junit.model.ITestElement.Result;
import org.eclipse.jdt.junit.model.ITestRunSession;
import org.eclipse.jdt.launching.IJavaLaunchConfigurationConstants;

public class TestObserver extends TestRunListener {
    final ILaunchConfiguration config;
    
    final AtomicInteger testCount = new AtomicInteger(0);
    final AtomicInteger skippedCount = new AtomicInteger(0);
    final AtomicBoolean finished = new AtomicBoolean(false);
    final AtomicReference<String> sessionName = new AtomicReference<String>(null);
    final AtomicReference<ITestRunSession> ourSession = new AtomicReference<ITestRunSession>(null);
    final List<ITestCaseElement> failures = Collections.synchronizedList(new ArrayList<ITestCaseElement>());

    public TestObserver(ILaunchConfiguration config) {
        super();
        this.config = config;
    }

    @Override
    public void sessionStarted(ITestRunSession session) {
        // Capture the first session — this is ours (launched just above).
        // If another session started before ours (user ran a test first),
        // it was already captured, so we skip it.
        if (ourSession.get() != null) return;
        if (!isOurSession(session, config)) return;
        ourSession.set(session);
        sessionName.set(session.getTestRunName());
    }
    
    @Override
    public void testCaseFinished(ITestCaseElement testCase) {
        if (!isOurSession(testCase.getTestRunSession(), config)) return;
        testCount.incrementAndGet();
        Result result = testCase.getTestResult(false);
        if (result == Result.ERROR || result == Result.FAILURE) {
            failures.add(testCase);
        } else if (result == Result.IGNORED) {
            skippedCount.incrementAndGet();
        }
    }
    
    @Override
    public void sessionFinished(ITestRunSession session) {
        if (!isOurSession(session, config)) return;
        finished.set(true);
    }
    
    /**
     * Checks whether a session belongs to our launch configuration.
     * Filters out events from concurrent test runs (e.g. user manually running
     * tests while the LLM's run is in progress).
     *
     * ITestRunSession lacks getLaunch(), so we match by project only.
     * Name matching was dropped because JUnit 5 runners may decorate the display
     * name, causing mismatches with the config name. Project matching is reliable
     * — same-project concurrent runs are extremely unlikely in practice.
     */
    private static boolean isOurSession(ITestRunSession session, ILaunchConfiguration ourConfig) {
        try {
            var project = session.getLaunchedProject();
            if (project == null) return true; // can't determine, accept
            String cProject = ourConfig.getAttribute(IJavaLaunchConfigurationConstants.ATTR_PROJECT_NAME, "");
            return project.getElementName().equals(cProject);
        } catch (CoreException e) {
            // If we can't determine the session's identity, accept it —
            // better to count extra events than miss our own.
            return true;
        }
    }
    
    // public (not package-private) so the PDE test bundle can reach it — separate OSGi classloader.
    public String formatResults(int maxErrors) {
        var sb = new StringBuilder();
        var ln = System.lineSeparator();

        sb.append("Test run: ").append(getSessionName()).append(ln);
        sb.append("Tests:    ").append(getTestCount()).append(ln);
        sb.append("Skipped:  ").append(getSkippedCount()).append(ln);
        sb.append("Failures: ").append(failures.size()).append(ln);

        for (int i = 0; i < Math.min(maxErrors, failures.size()); ++i) {
            sb.append(formatFailure(failures.get(i))).append(ln);
        }
        if (failures.size() > maxErrors) {
            sb.append("Errors capped — fix the first " + maxErrors + " problems, or run a specific test class");
        }
        return sb.toString();
    }
    
    private static String formatFailure(ITestCaseElement testCase) {
        var sb = new StringBuilder();
        sb.append("testClassName: ").append(testCase.getTestClassName())
          .append("\nmethod: ").append(testCase.getTestMethodName());

        var trace = testCase.getFailureTrace();
        if (trace != null) {
            if (trace.getExpected() != null) {
                sb.append("\n  Expected: ").append(trace.getExpected());
            }
            if (trace.getActual() != null) {
                sb.append("\n  Actual:   ").append(trace.getActual());
            }
            if (trace.getTrace() != null) {
                sb.append("\nTrace:\n").append(trace.getTrace());
            }
        }
        return sb.toString();
    }

    public int getTestCount() {
        return testCount.get();
    }

    public int getSkippedCount() {
        return skippedCount.get();
    }

    public boolean getFinished() {
        return finished.get();
    }

    public String getSessionName() {
        return sessionName.get();
    }

    public ITestRunSession getOurSession() {
        return ourSession.get();
    }

    public List<ITestCaseElement> getFailures() {
        return failures;
    }
    
    void setTestCount(int val) {
        testCount.set(val);
    }
    void addFailure(ITestCaseElement failure) {
        this.failures.add(failure);
    }
}
