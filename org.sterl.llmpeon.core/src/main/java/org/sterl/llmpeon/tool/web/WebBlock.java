package org.sterl.llmpeon.tool.web;

import java.util.regex.Pattern;

import org.sterl.llmpeon.agent.model.HarnessInput;
import org.sterl.llmpeon.agent.model.TaggedInput;
import org.sterl.llmpeon.shared.FileLines;

/** R-WEB-16: one-line heads and defused raw markers keep foreign content inside its frame. */
final class WebBlock {
    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\u0085\\u2028\\u2029]+");

    private WebBlock() {}

    static String of(String subject, String content) {
        return new HarnessInput(TaggedInput.WEB_HEAD + oneLine(subject), content).toString();
    }

    static String lines(String subject, String text, int start, int end) {
        return of(subject, FileLines.extract(text, start, end).replaceFirst("\\R$", ""));
    }

    static String oneLine(String content) {
        return WHITESPACE.matcher(content).replaceAll(" ").strip();
    }

    static String defuse(String content) {
        return content.replaceAll("(?m)^//--", "// --");
    }
}
