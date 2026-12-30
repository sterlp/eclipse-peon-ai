package org.sterl.llmpeon.test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.eclipse.core.runtime.ILogListener;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Platform;

/**
 * Counts Platform-Log entries for plugin tests (ADR-0085): an entry counts only when BOTH the
 * severity (at or above the floor, so WARNING and ERROR are seen) and the message family match —
 * the raw listener sees every entry of the running workbench, including other tests'.
 *
 * <p>For synchronously emitting code: no frame trace, no waiting. A test whose log comes from a
 * job that logs after its body returned needs the emitter stack and stays on
 * {@code McpConnectionServiceTest.PlatformLogCapture} until that migration lands
 * (docs/open-points.md).</p>
 *
 * <p>Always unregister in a {@code finally} — the listener lives on the platform bundle and outlives
 * the test otherwise.</p>
 */
public final class PlatformLogWatch implements AutoCloseable {

    private record Entry(String plugin, IStatus status, String thread) {}

    private static final int REPORT_ENTRY_CAP = 40;

    private final List<Entry> entries = new CopyOnWriteArrayList<>();
    private final ILogListener listener = (status, plugin) -> entries
            .add(new Entry(plugin, status, Thread.currentThread().getName()));

    /** Attaches to the platform log; close (or {@code close()} in a {@code finally}) to detach. */
    public static PlatformLogWatch start() {
        var watch = new PlatformLogWatch();
        Platform.addLogListener(watch.listener);
        return watch;
    }

    private PlatformLogWatch() {}

    /** Entries at or above {@code severityFloor} whose message contains {@code family}. */
    public List<IStatus> entries(int severityFloor, String family) {
        var found = new java.util.ArrayList<IStatus>();
        for (var entry : entries) {
            if (matches(entry.status(), severityFloor, family)) found.add(entry.status());
        }
        return List.copyOf(found);
    }

    public int count(int severityFloor, String family) {
        return entries(severityFloor, family).size();
    }

    /** Forgets everything seen so far — the listener stays attached. */
    public void clear() {
        entries.clear();
    }

    /** Witness for a red run: one line per entry, bundle, severity and thread included. */
    public String report() {
        var sb = new StringBuilder("platform-logs=").append(entries.size());
        for (var entry : entries.stream().limit(REPORT_ENTRY_CAP).toList()) {
            sb.append(System.lineSeparator()).append("plugin=").append(entry.plugin())
                    .append(" sev=").append(entry.status().getSeverity())
                    .append(" thread=").append(entry.thread())
                    .append(" | ").append(firstLine(entry.status().getMessage()));
        }
        if (entries.size() > REPORT_ENTRY_CAP) {
            sb.append(System.lineSeparator()).append("... +").append(entries.size() - REPORT_ENTRY_CAP)
                    .append(" more of ").append(entries.size());
        }
        return sb.toString();
    }

    @Override
    public void close() {
        Platform.removeLogListener(listener);
    }

    private static boolean matches(IStatus status, int severityFloor, String family) {
        if (status.getSeverity() < severityFloor) return false;
        if (contains(status.getMessage(), family)) return true;
        // a logged-and-swallowed failure carries the family on the exception, not in the status
        // message — checking only the message would let exactly that "fix" pass as clean
        for (var t = status.getException(); t != null; t = t.getCause()) {
            if (contains(t.getMessage(), family)) return true;
        }
        return false;
    }

    private static boolean contains(String message, String family) {
        return message != null && message.contains(family);
    }

    private static String firstLine(String message) {
        if (message == null) return "<no message>";
        var newline = message.indexOf('\n');
        return newline < 0 ? message : message.substring(0, newline);
    }
}
