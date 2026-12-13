package org.sterl.llmpeon.test;

import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.List;

import org.junit.Test;

/**
 * Scroll lock: while locked, appended chat output must not jump the view to the bottom. Asserted
 * on the shipped {@code resources/chat/chat.html} — see {@link ChatHtmlSource}.
 */
public class ChatHtmlScrollLockTest {

    // Alle Auto-Scroll-Pfade (toolMessage, appendMessage, appendDiff, live-status) laufen durch
    // autoScrollToBottom — der Guard dort deckt sie alle ab.
    @Test
    public void autoScrollHonoursTheScrollLock() throws IOException {
        var html = ChatHtmlSource.load();

        var auto = ChatHtmlSource.functionBody(html, "autoScrollToBottom");
        assertTrue("autoScrollToBottom must bail while scrollLocked:\n" + auto,
                auto.contains("scrollLocked"));
        assertTrue("scrollLocked must default to false (follow mode):\n" + html,
                html.contains("let scrollLocked = false"));
        // Each auto-append path must follow through the guarded wrapper, not the raw jump.
        for (String fn : List.of("toolMessage", "updateLiveResponse", "appendMessage", "appendDiff")) {
            var body = ChatHtmlSource.functionBody(html, fn);
            assertTrue(fn + " must follow via autoScrollToBottom:\n" + body,
                    body.contains("autoScrollToBottom()"));
        }
    }

    // R-UI1: the question widget scrolls into view via the host command "scrollToBottom" —
    // an explicit request must never be suppressed by the lock.
    @Test
    public void explicitScrollToBottomBypassesTheScrollLock() throws IOException {
        var html = ChatHtmlSource.load();

        var body = ChatHtmlSource.functionBody(html, "scrollToBottom");
        assertTrue("the explicit scrollToBottom must stay unconditional:\n" + body,
                !body.contains("scrollLocked"));
    }

    @Test
    public void setScrollLockCommandIsHandledAndUnlockResumesFollowing() throws IOException {
        var html = ChatHtmlSource.load();

        assertTrue("java host command channel must handle setScrollLock:\n" + html,
                html.contains("case \"setScrollLock\":"));
        var start = html.indexOf("case \"setScrollLock\":");
        var caseBody = html.substring(start, html.indexOf("break;", start));
        assertTrue("locking must freeze the reader in place — only unlocking may scroll:\n" + caseBody,
                caseBody.contains("if (!scrollLocked) scrollToBottom()"));
    }

    // While locked, the live-status overlay covers history — its chunk preview shrinks.
    @Test
    public void liveStatusOverlayShrinksWhileLocked() throws IOException {
        var html = ChatHtmlSource.load();

        assertTrue("setScrollLock must toggle the scroll-locked body class:\n" + html,
                html.contains("classList.toggle(\"scroll-locked\""));
        assertTrue("the locked state must shrink the live-chunk preview:\n" + html,
                html.contains("body.scroll-locked .live-chunk"));
    }
}