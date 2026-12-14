package org.sterl.llmpeon.test;

import static org.junit.Assert.assertTrue;

import java.io.IOException;

import org.junit.Test;

/**
 * Rule 9 (org.sterl.llmpeon/docs/streaming-display.md): an appended chat message is not the end of
 * the work, so it must not close the live status any more — only the natural end points do (END
 * chunk, turn/lock end, and the explicit QUESTION widget). Asserted on the shipped
 * {@code resources/chat/chat.html} itself — see {@link ChatHtmlSource}.
 */
public class ChatHtmlLiveStatusTest extends AbstractUnitTest {

    // R9: appendMessage versteckt den Live-Status nicht, appendDiff und der explizite Befehl tun es weiterhin
    @Test
    public void appendMessageNoLongerHidesTheLiveStatus() throws IOException {
        var html = ChatHtmlSource.load();

        // THEN — appending a message leaves the status alone …
        var appendMessage = ChatHtmlSource.functionBody(html, "appendMessage");
        assertTrue("appendMessage must stop hiding the live status:\n" + appendMessage,
                !appendMessage.contains("hideLiveStatus"));
        // AND — a diff IS a final result, so it keeps closing the status …
        assertTrue("appendDiff must keep hiding the live status:\n" + ChatHtmlSource.functionBody(html, "appendDiff"),
                ChatHtmlSource.functionBody(html, "appendDiff").contains("hideLiveStatus()"));
        // AND — the Java-side command channel and the mechanism itself stay untouched: only the
        // call from appendMessage was removed, not the ability to hide.
        assertTrue("explicit hide command must stay:\n" + html, html.contains("case \"hideLiveStatus\":"));
        assertTrue("hideLiveStatus must stay defined:\n" + html, html.contains("function hideLiveStatus()"));
    }
}