package org.sterl.llmpeon.test;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.sterl.llmpeon.parts.ai.McpProblemReporter;
import org.sterl.llmpeon.parts.config.McpConnectionService;

/**
 * R-TABS-12 (org.sterl.llmpeon/docs/tabs/chat-tabs.md), the clause the tab tests cannot reach: a text
 * that names no server is delivered as it stands — a gate that cannot tell which server a problem
 * belongs to must not decide about it. Dropping such a line is the silent kind, so it is pinned here
 * on the gate itself. The counted half (one line per server per window) belongs to
 * {@code ChatSessionPanelMcpProblemTest}, which observes it through real panels.
 */
public class McpProblemReporterTest {

    /** A real problem text of the config UI: no server named, so nothing for the gate to key on. */
    private static final String NO_SERVER = "Could not load the MCP server list: config missing";

    @Test
    public void aTextWithoutAServerNameIsDeliveredUnchanged() {
        var reporter = new McpProblemReporter();
        var delivered = new ArrayList<String>();

        // WHEN an unattributable problem arrives
        reporter.report(NO_SERVER, delivered::add);

        // THEN it reaches the chat unchanged
        assertEquals("the gate may not drop what it cannot attribute",
                List.of(NO_SERVER), delivered);
    }

    @Test
    public void anUnattributableTextIsNotSilencedByAnAlreadyReportedServer() {
        var reporter = new McpProblemReporter();
        var delivered = new ArrayList<String>();
        var github = McpConnectionService.problemMessage("github", "connect", "connection refused");

        // GIVEN github already had its message in this window
        reporter.report(github, delivered::add);

        // WHEN texts without a server follow, twice
        reporter.report(NO_SERVER, delivered::add);
        reporter.report(NO_SERVER, delivered::add);

        // THEN both pass — a marker set for one server says nothing about a text naming none
        assertEquals("github once, then both unattributable lines — the gate counts servers only",
                List.of(github, NO_SERVER, NO_SERVER), delivered);
    }
}
