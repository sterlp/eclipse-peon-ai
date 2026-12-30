package org.sterl.llmpeon.parts.ai;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.sterl.llmpeon.mcp.CodegraphProbe;
import org.sterl.llmpeon.mcp.CodegraphServerFactory;
import org.sterl.llmpeon.mcp.McpServerConfig;
import org.sterl.llmpeon.mcp.McpService;
import org.sterl.llmpeon.parts.PeonConstants;
import org.sterl.llmpeon.parts.shared.JdtUtil;
import org.sterl.llmpeon.tool.ToolService;

/**
 * Lifecycle owner of the built-in Codegraph connection (ADR-0068): probes the index (project
 * folder upward to the Git root, R-CG-2) and the binary hint for the active project and keeps
 * the "codegraph" MCP group in sync across all agent-facing registries. Failure-isolated from
 * the user MCP group (R-CG-3), no reconnect churn (R-CG-4), no connect attempts without an
 * index (R-CG-1/2). State is RAM-only — no persistence, no UI config (v1).
 *
 * <p>ADR-0069: this service is the OWNER of the single codegraph {@link McpService} — it
 * creates it, calls {@code connect()} exactly once and is its only closer (owner closes last,
 * after detaching every registry). The registries merely ADOPT the service
 * ({@code adoptMcpGroup}), so exactly one {@code serve --mcp} process exists per workDir.
 *
 * <p>R-SC-1 (org.sterl.llmpeon/docs/tabs/shared-connections.md): a chat window holds exactly ONE of
 * these, owned by the view host through {@link ChatWindowServices}. Chat tabs no longer build a
 * connection each — they {@link #attach(ToolService)} their registries and {@link #detach(ToolService)}
 * them on close, which is what keeps the "one live server per workDir" invariant (core R-CG-4) intact
 * for a window with N tabs.</p>
 */
public class CodegraphConnectionService {

    private static final ILog LOG = Platform.getLog(CodegraphConnectionService.class);

    /** The built-in MCP group — the reserved server name (R-CG-11). */
    public static final String GROUP = CodegraphServerFactory.NAME;

    public enum Kind { OFF, CONNECTED, ERROR }

    /** Connection state — the tooltip is built here so it stays OSGi-testable without SWT.
     *  {@code instructions} is captured at connect (null otherwise) and rides in the state,
     *  so the turn-context item reads one live object. */
    public record State(Kind kind, IProject project, String reason, String instructions) {
        public State(Kind kind, IProject project, String reason) {
            this(kind, project, reason, null);
        }
        public String tooltip() {
            var name = project == null ? "" : project.getName();
            return switch (kind) {
                case CONNECTED -> "Codegraph: " + name + " — codegraph_explore available";
                case ERROR -> "Codegraph error (" + name + "): " + reason;
                case OFF -> "Codegraph OFF: " + reason;
            };
        }
    }

    private final Supplier<IProject> projectRef;
    /**
     * The agent-facing registries that ADOPT this window's codegraph group. A chat tab attaches its
     * two registries when it opens and detaches them when it closes, so the list changes on the UI
     * thread while {@link #apply()} iterates it on the apply-job thread — copy-on-write IS the
     * synchronisation (snapshot iteration, no lock, no torn read).
     */
    private final CopyOnWriteArrayList<ToolService> registries;
    private volatile CodegraphProbe probe;

    private volatile State state = new State(Kind.OFF, null, "no active project");
    /** Identity of the live connection (churn compare, R-CG-4). */
    private volatile Path connectedWorkDir;
    /** ADR-0069: the owned, currently-live codegraph service (this service is its only closer). */
    private volatile McpService liveService;

    private final Job applyJob = Job.create("Codegraph apply", monitor -> {
        apply();
        return Status.OK_STATUS;
    });

    /** Every tab's header listens on the ONE window state — added/removed on the UI thread. */
    private final CopyOnWriteArrayList<Consumer<State>> stateListeners = new CopyOnWriteArrayList<>();

    public CodegraphConnectionService(Supplier<IProject> projectRef, List<ToolService> registries, CodegraphProbe probe) {
        this.projectRef = projectRef;
        this.registries = new CopyOnWriteArrayList<>(registries);
        this.probe = probe;
    }

    /** Schedules the (coalescing) apply — schedule() is idempotent; a running job re-compares afterwards. */
    public void projectChanged() {
        applyJob.schedule();
    }

    /**
     * Attaches one agent-facing registry (a tab's shared registry or its Jon registry). Idempotent.
     * If the window is already connected, the newcomer adopts the LIVE group immediately — a tab
     * that opens after the connect must not wait for the next project change to see the tool
     * (R-SC-1, org.sterl.llmpeon/docs/tabs/shared-connections.md). Otherwise the next
     * {@link #apply()} adopts it like every other registry.
     */
    public void attach(ToolService registry) {
        if (registry == null || !registries.addIfAbsent(registry)) return;
        var live = liveService;
        if (state.kind() == Kind.CONNECTED && live != null) registry.adoptMcpGroup(GROUP, live);
    }

    /**
     * Detaches one registry — what a closing tab does. It gives up its SHARE only: the group leaves
     * that registry, the connection keeps running for the tabs that remain. Closing is the owner's
     * job ({@link #disconnect()}, ADR-0069), so this never touches the live service. Repeat calls do
     * nothing: a tab that is torn down twice must not release the group twice.
     */
    public void detach(ToolService registry) {
        if (registry == null || !registries.remove(registry)) return;
        registry.disconnectMcp(GROUP);
    }

    /**
     * Synchronous apply body (test seam): probes the LATEST project state and brings the
     * "codegraph" MCP group in sync on every registry. Never touches the user MCP group.
     */
    public IStatus apply() {
        var project = projectRef.get();
        if (project == null) return applyOff(null, "no active project");
        var disk = JdtUtil.diskPathOf(project);
        var diskPath = disk == null ? null : Path.of(disk);
        if (diskPath == null) return applyOff(project, "no active project");
        // The INDEX decides whether we start (R-CG-2): the project folder or an ancestor up to
        // the Git root — the found directory is the server's workDir
        var workDir = probe.findIndexWorkDir(diskPath).orElse(null);
        if (workDir == null) return applyOff(project, "no .codegraph index — run codegraph init in the project");
        // The binary is a hint, not a gate (R-CG-2): a miss falls back to the PATH command
        var binary = probe.findBinary().orElse(null);

        // Churn compare: already connected to the desired workDir → nothing to do (R-CG-4)
        if (state.kind() == Kind.CONNECTED && connectedWorkDir != null && connectedWorkDir.equals(workDir)) {
            return Status.OK_STATUS;
        }

        // ADR-0069 owner flow: detach the codegraph group on every registry (registries never
        // close — R-CG-3), close the previous generation, then connect EXACTLY ONCE and adopt
        // into all registries — exactly one live `serve --mcp` per workDir (R-CG-4)
        for (var registry : registries) registry.disconnectMcp(GROUP);
        closeLiveService();
        var config = CodegraphServerFactory.create(binary, workDir);
        var service = createMcpService(config);
        try {
            service.connect();
            for (var registry : registries) registry.adoptMcpGroup(GROUP, service);
        } catch (Exception e) {
            // Symmetric cleanup on failure — the owner closes the failed service
            service.disconnect();
            for (var registry : registries) registry.disconnectMcp(GROUP);
            LOG.info("Codegraph connect failed for " + project.getName() + ": " + e.getMessage());
            connectedWorkDir = null;
            var detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            setState(new State(Kind.ERROR, project, "codegraph could not be started: " + detail + " (installed? PATH?)"));
            return new Status(IStatus.ERROR, PeonConstants.PLUGIN_ID, "Codegraph connect failed: " + e.getMessage(), e);
        }
        liveService = service; // only after connect + full adopt
        // Capture the instructions BEFORE the state flip (the state callback must see the new value)
        var captured = service.instructionsOf(CodegraphServerFactory.NAME).orElse(null);
        connectedWorkDir = workDir;
        setState(new State(Kind.CONNECTED, project, null, captured));
        return Status.OK_STATUS;
    }

    /** Negative probe: detaches the stale codegraph group (if any), closes the owned service
     *  and sets the OFF state. */
    private IStatus applyOff(IProject project, String reason) {
        for (var registry : registries) registry.disconnectMcp(GROUP);
        closeLiveService();
        connectedWorkDir = null;
        setState(new State(Kind.OFF, project, reason));
        return Status.OK_STATUS;
    }

    public State state() {
        return state;
    }

    /** Dispose: cancels pending applies, detaches the codegraph group on every registry and
     *  closes the owned service (no process leak). */
    public void disconnect() {
        applyJob.cancel();
        for (var registry : registries) registry.disconnectMcp(GROUP);
        closeLiveService();
        connectedWorkDir = null;
        setState(new State(Kind.OFF, null, "disconnected"));
    }

    private void setState(State newState) {
        this.state = newState;
        for (var listener : stateListeners) listener.accept(newState);
    }

    /**
     * Adds one state listener — every open tab has its own, all read the same window state.
     * Invoked on the apply-job thread; the view wraps it in the UI thread (D9/I5).
     *
     * @return the unregister token; a tab MUST run it when it closes, or its header keeps being
     *         called through a disposed widget tree
     */
    public Runnable addStateListener(Consumer<State> listener) {
        if (listener == null) return () -> {};
        stateListeners.add(listener);
        return () -> stateListeners.remove(listener);
    }

    /**
     * ADR-0069 test seam: swappable McpService factory (tests adopt canned fakes).
     */
    public McpService createMcpService(McpServerConfig config) {
        return new McpService(List.of(config));
    }

    /** Test seam: swaps the probe (the constructor wires the real DefaultCodegraphProbe; tests
     *  stub it to control the index lookup — R-CG-7 negative guard). */
    public void setProbe(CodegraphProbe probe) {
        this.probe = probe;
    }

    /** ADR-0069: the owner closes the previous generation — volatile read, null out, disconnect. */
    private void closeLiveService() {
        var s = liveService;
        liveService = null;
        if (s != null) s.disconnect();
    }
}
