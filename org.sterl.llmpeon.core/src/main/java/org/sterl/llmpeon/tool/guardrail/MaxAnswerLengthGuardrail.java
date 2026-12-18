package org.sterl.llmpeon.tool.guardrail;

import java.util.regex.Pattern;
import org.sterl.llmpeon.shared.OutputTrim;

public final class MaxAnswerLengthGuardrail implements ToolGuardrail {
    public static final String TRIM_NOTE = "(result trimmed: original %s chars, shown %s — limit your result)";
    public static final Pattern TRIM_NOTE_PATTERN = Pattern.compile("^" + Pattern.quote(TRIM_NOTE)
            .replace("%s", "\\E[0-9]+\\Q") + "$");
    private final int maxChars;

    public MaxAnswerLengthGuardrail(int maxChars) {
        if (maxChars <= 0) throw new IllegalArgumentException("maxChars must be positive");
        this.maxChars = maxChars;
    }

    @Override
    public String apply(ToolView tool, String result) {
        if (result.length() <= maxChars) return result;
        var shown = OutputTrim.trimText(result, maxChars);
        return shown + "\n" + TRIM_NOTE.formatted(result.length(), shown.length());
    }
}
