package org.sterl.llmpeon.parts.tab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.junit.Test;
import org.sterl.llmpeon.parts.config.McpConnectionService;
import org.sterl.llmpeon.parts.widget.ChatMarkdownWidget;
import org.sterl.llmpeon.test.AbstractIntegrationTest;
import org.sterl.llmpeon.test.SwtUi;
import org.sterl.llmpeon.tool.model.SimpleMessage;
import org.sterl.llmpeon.tool.model.SimpleMessage.Type;

/**
 * R-TABS-12 (org.sterl.llmpeon/docs/tabs/chat-tabs.md): every tab owns its MCP connection, so N tabs
 * report one broken server N times. The window's gate lets the first of them through — the user reads
 * one message per server per window, and never one message fewer when a second server breaks.
 *
 * <p>Observed through a recording {@link ChatMarkdownWidget} per panel: the panel builds its own chat
 * widget in its constructor, and what it appends there is exactly what the user would read. The
 * emission goes through the handler the panel itself installed on its own connection service — the
 * same call the service makes — so the wiring is part of the proof, not only the gate.</p>
 */
public class ChatSessionPanelMcpProblemTest extends AbstractIntegrationTest {

    // The producer's own template, never a hand-written copy of it: if the text and the reader's
    // pattern ever drift apart, these tests go red instead of quietly accepting a new wording.
    private static final String GITHUB_REFUSED = McpConnectionService.problemMessage("github", "connect",
            "connection refused");
    private static final String GITHUB_LOGIN = McpConnectionService.problemMessage("github", "login",
            "OAuth2 login required");
    private static final String JIRA_NOT_FOUND = McpConnectionService.problemMessage("jira", "connect",
            "404 not found");

    // UC-TABS-14
    @Test
    public void oneWindowReadsOneBrokenServerOnceAndStillReadsTheSecondServer() throws Exception {
        var window = SwtUi.ui(ChatPanelFixtures::oneWindow);
        var first = SwtUi.ui(() -> recordingChat(window.openTab()));
        var second = SwtUi.ui(() -> recordingChat(window.openTab()));
        try {
            // GIVEN both tabs of the window report the same server as failing
            emitProblemOf(first, GITHUB_REFUSED);
            emitProblemOf(second, GITHUB_REFUSED);

            // THEN the window reads it once, with server and reason unchanged
            assertEquals("the tab that reported first carries the message: " + first.texts(),
                    1, first.texts().size());
            assertEquals("server and reason reach the chat unchanged", GITHUB_REFUSED, first.texts().get(0));
            assertEquals("and it reads as a problem, not as chat", Type.PROBLEM,
                    first.messages().get(0).role());
            assertEquals("a second tab of the same window must not repeat the same server",
                    List.of(), second.texts());

            // WHEN the same server fails again, for another reason
            emitProblemOf(second, GITHUB_LOGIN);

            // THEN nothing is added — R-TABS-12 counts servers, and a window says each one once
            assertEquals("github already had its message in this window", List.of(), second.texts());
            assertEquals("the window still shows exactly one line about it", 1, first.texts().size());

            // WHEN a DIFFERENT server fails
            emitProblemOf(second, JIRA_NOT_FOUND);

            // THEN it gets its own line — folding two servers into one is what the rule forbids
            assertEquals("another server speaks for itself: " + second.texts(),
                    List.of(JIRA_NOT_FOUND), second.texts());
            assertEquals("and nothing was taken from the first tab", 1, first.texts().size());
        } finally {
            SwtUi.ui(() -> {
                window.close(first.panel(), second.panel());
                return null;
            });
        }
    }

    // UC-TABS-14
    @Test
    public void anotherWindowReportsTheSameServerForItself() throws Exception {
        var window = SwtUi.ui(ChatPanelFixtures::oneWindow);
        var tab = SwtUi.ui(() -> recordingChat(window.openTab()));
        var otherWindow = SwtUi.ui(ChatPanelFixtures::oneWindow);
        var otherTab = SwtUi.ui(() -> recordingChat(otherWindow.openTab()));
        try {
            // GIVEN one window has already read the failure
            emitProblemOf(tab, GITHUB_REFUSED);

            // WHEN a second window reports the same server
            emitProblemOf(otherTab, GITHUB_REFUSED);

            // THEN the second window reads its own message — the gate lives and dies with a window;
            // a static one would outlive the view and silence the next window for that server.
            assertEquals("the first window keeps its line: " + tab.texts(), 1, tab.texts().size());
            assertEquals("a second window is not covered by the first window's message",
                    List.of(GITHUB_REFUSED), otherTab.texts());
        } finally {
            SwtUi.ui(() -> {
                window.close(tab.panel());
                otherWindow.close(otherTab.panel());
                return null;
            });
        }
    }

    // --- helpers ---

    /** The panel plus a chat widget recording what the panel appends — what the user would read. */
    private static Panel recordingChat(ChatPanelFixtures.Tab tab) {
        var chat = new RecordingChat(tab.parent());
        setField(tab.panel(), "chatHistory", chat);
        return new Panel(tab.panel(), chat);
    }

    /**
     * Emits the way the connection service does: the handler THIS panel installed on ITS OWN service
     * gets the ready-made text of {@code McpConnectionService#connectFailure}, then the posted
     * asyncExec runs. Reading the field is the only way in — production installs the handler inside
     * the panel constructor and hands nothing back. The call itself stays on the UI thread: the async
     * hop is ChatModelComboWidgetTest's claim, here the count is.
     */
    private static void emitProblemOf(Panel panel, String message) {
        Consumer<String> handler = getField(panel.panel().getService().getMcpConnectionService(),
                "problemHandler");
        assertTrue("a panel must install a problem handler on its own connection service",
                handler != null);
        handler.accept(message);
        SwtUi.drainUiEvents();
    }

    private record Panel(ChatSessionPanel panel, RecordingChat chat) {

        List<SimpleMessage> messages() {
            return chat().recorded;
        }

        List<String> texts() {
            return chat().recorded.stream().map(SimpleMessage::message).toList();
        }
    }

    /** The production chat widget, keeping the messages instead of rendering them. */
    private static class RecordingChat extends ChatMarkdownWidget {

        private final List<SimpleMessage> recorded = new ArrayList<>();

        RecordingChat(Composite parent) {
            super(parent, SWT.NONE);
        }

        @Override
        public void appendMessage(SimpleMessage msg) {
            recorded.add(msg);
        }
    }
}
