package org.sterl.llmpeon.parts.tools.test;

import static org.junit.Assert.assertTrue;

import java.time.Duration;

import org.eclipse.jdt.junit.model.ITestCaseElement;
import org.eclipse.jdt.junit.model.ITestElementContainer;
import org.eclipse.jdt.junit.model.ITestRunSession;
import org.junit.Test;
import org.sterl.llmpeon.MutableClock;
import org.sterl.llmpeon.parts.tools.EclipseRunTestTool;
import org.sterl.llmpeon.shared.CallStats;

public class TestObserverTest {

    // UC-TD-3
    @Test
    public void timeoutReportUsesMeasuredDuration() {
        // GIVEN a run that timed out after 175s of measured time
        var clock = new MutableClock();
        var stats = new CallStats(clock);
        clock.advance(Duration.ofSeconds(175));
        var listener = new TestObserver(null);
        listener.setTestCount(10);
        listener.addFailure(new ITestCaseElement() {
            
            @Override
            public ITestRunSession getTestRunSession() {
                // TODO Auto-generated method stub
                return null;
            }
            
            @Override
            public Result getTestResult(boolean includeChildren) {
                return null;
            }
            
            @Override
            public ProgressState getProgressState() {
                return null;
            }
            
            @Override
            public ITestElementContainer getParentContainer() {
                return null;
            }
            
            @Override
            public FailureTrace getFailureTrace() {
                return new FailureTrace("Some cool trace", "expected", "found");
            }
            
            @Override
            public double getElapsedTimeInSeconds() {
                return 3;
            }
            
            @Override
            public String getTestMethodName() {
                return "testMethod";
            }
            
            @Override
            public String getTestClassName() {
                return "testClass";
            }
        });

        // WHEN the timeout report is built
        String report = EclipseRunTestTool.timeoutReport(listener, 2, stats);

        // THEN stats precede the measured duration and counters
        System.err.println(report);
        assertTrue("measured duration", report.startsWith("(2m 55s, 14:34)" + System.lineSeparator() + "Test run timed out after 2m 55s"));
        // AND
        assertTrue("counters", report.contains("Tests:    10"));
        assertTrue("counters", report.contains("Failures: 1"));
        // AND
        assertTrue("counters", report.contains("""
                testClassName: testClass
                method: testMethod
                  Expected: expected
                  Actual:   found
                Trace:
                Some cool trace
                """));
    }
}
