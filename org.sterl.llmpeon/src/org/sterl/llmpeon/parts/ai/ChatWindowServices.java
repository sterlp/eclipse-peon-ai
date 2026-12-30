package org.sterl.llmpeon.parts.ai;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Objects;

import org.sterl.llmpeon.context.UserContext;
import org.sterl.llmpeon.parts.tools.memory.WorkspaceMemoryTool;

/**
 * The objects one Eclipse chat window owns exactly once: the shared workspace context, the single
 * guideline store and the single codegraph connection. The view host builds this at window creation
 * and hands the SAME instance to every tab, so no tab can build a second one of anything
 * (org.sterl.llmpeon/docs/tabs/chat-tabs-architektur.md "Ownership of the window-scoped objects").
 *
 * <p>One carrier on purpose: the next window-scoped object (the MCP set of
 * org.sterl.llmpeon/docs/tabs/shared-connections.md R-SC-2) is a new field plus one accessor here —
 * never another constructor parameter down the host → pane → panel → service chain. Objects nobody
 * builds from outside (the R-TABS-12 failure gate) are constructed in place. Read-only after
 * construction; no static holder anywhere (R-TABS-6).</p>
 */
public final class ChatWindowServices {

    private final UserContext context;
    private final WorkspaceMemoryTool memoryTool;
    private final CodegraphConnectionService codegraph;
    private final McpProblemReporter mcpProblems = new McpProblemReporter();
    private final AtomicBoolean closed = new AtomicBoolean();

    public ChatWindowServices(UserContext context, WorkspaceMemoryTool memoryTool,
            CodegraphConnectionService codegraph) {
        this.context = Objects.requireNonNull(context, "the window's one workspace context");
        this.memoryTool = Objects.requireNonNull(memoryTool,
                "the window's one guideline store — every tab shares it (ADR-0087)");
        this.codegraph = Objects.requireNonNull(codegraph,
                "the window's one codegraph connection (R-SC-1)");
    }

    public UserContext context() {
        return context;
    }

    public WorkspaceMemoryTool memoryTool() {
        return memoryTool;
    }

    public CodegraphConnectionService codegraph() {
        return codegraph;
    }

    /** The window's one server-failure gate: one message per server per window (R-TABS-12). */
    public McpProblemReporter mcpProblems() {
        return mcpProblems;
    }

    /**
     * Window teardown — the owner closes LAST (ADR-0069): every tab must have detached its own
     * registries before this runs, because a detached tab is the only thing that ever lets go of a
     * group while the window lives. Repeat calls do nothing, so a host torn down twice cannot close
     * a connection twice.
     */
    public void close() {
        if (closed.compareAndSet(false, true)) {
            codegraph.disconnect();
        }
    }
}
