package org.sterl.llmpeon.parts.ai;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Lets one broken MCP server reach the user once per window, not once per tab
 * (R-TABS-12, org.sterl.llmpeon/docs/tabs/chat-tabs.md).
 *
 * <p>This is a WORKAROUND and is named here as such: every tab still owns its own
 * {@code McpConnectionService}, so N tabs report one failing server N times. The real fix is the
 * shared per-window MCP stack — org.sterl.llmpeon/docs/tabs/shared-connections.md R-SC-2, parked,
 * with org.sterl.llmpeon.core/docs/lanes.md R-LANE-4 as the mechanism behind it. Until that is
 * built, only the reading is corrected; nothing here shares a connection, and nobody should read
 * this class as the design.</p>
 *
 * <p>Lifetime is the window: the instance hangs on {@link ChatWindowServices} and is never static —
 * a static collector would outlive the view and merge two windows into one silent message. Accepted
 * with that scope: inside one window a server that already spoke stays quiet, even when it fails
 * again for another reason, because R-TABS-12 counts servers and not messages.</p>
 */
public final class McpProblemReporter {

    /**
     * Both problem texts of McpConnectionService (#connectFailure, #loginFailure) start with
     * "MCP server '&lt;name&gt;' failed to ...", so the server name is the one stable handle a
     * message offers without changing that service.
     */
    private static final Pattern REPORTED_SERVER = Pattern.compile("MCP server '([^']+)'");

    private final Set<String> reportedServers = ConcurrentHashMap.newKeySet();

    /**
     * Hands the first message of a server to {@code deliver} and drops the later ones of that same
     * server. A text that names no server is delivered as it stands: a gate that cannot tell which
     * server a problem belongs to must not decide about it.
     *
     * @param message the ready-made problem text from the connection service
     * @param deliver the receiving tab's route to its chat — reached at most once per server
     */
    public void report(String message, Consumer<String> deliver) {
        if (message == null) {
            return;
        }
        var server = REPORTED_SERVER.matcher(message);
        if (!server.find() || reportedServers.add(server.group(1))) {
            deliver.accept(message);
        }
    }
}
