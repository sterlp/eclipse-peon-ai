package org.sterl.llmpeon.test;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.eclipse.core.runtime.FileLocator;
import org.eclipse.core.runtime.Path;
import org.osgi.framework.FrameworkUtil;
import org.sterl.llmpeon.parts.widget.ChatMarkdownWidget;

/**
 * Fixture for tests that assert on the shipped {@code resources/chat/chat.html} itself — the
 * browser is the implementation, so the file IS the behaviour and a Java-side test could only
 * re-state the intent.
 */
final class ChatHtmlSource {

    private ChatHtmlSource() {}

    /** The shipped html of the host bundle, read the way the widget locates it. */
    static String load() throws IOException {
        var url = FileLocator.find(FrameworkUtil.getBundle(ChatMarkdownWidget.class),
                new Path("resources/chat/chat.html"), null);
        assertNotNull("chat.html must ship inside the bundle", url);
        try (var in = url.openStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * One function, from its signature to the closing brace at the file's function indent.
     * Deliberately dumb: a chat.html reformat that moves that indent fails here loudly instead of
     * quietly testing nothing.
     */
    static String functionBody(String html, String name) {
        var start = html.indexOf("function " + name + "(");
        assertTrue("function " + name + "( not found in chat.html", start >= 0);
        var end = html.indexOf("\n        }", start);
        assertTrue("closing brace of function " + name + " not found — update the extractor to the new format",
                end > start);
        var body = html.substring(start, end);
        assertTrue("body of " + name + " looks unrealistically short:\n" + body, body.length() > 80);
        return body;
    }
}