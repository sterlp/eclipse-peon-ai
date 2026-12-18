package org.sterl.llmpeon.tool.guardrail;

import org.sterl.llmpeon.agent.model.TaggedInput;

public final class UntrustedToolGuardrail implements ToolGuardrail {
    @Override
    public String apply(ToolView tool, String result) {
        if (!tool.untrusted()) return result;
        int last = result.lastIndexOf('\n');
        String tail = result.substring(last + 1);
        boolean trimmed = MaxAnswerLengthGuardrail.TRIM_NOTE_PATTERN.matcher(tail).matches();
        String content = trimmed ? (last < 0 ? "" : result.substring(0, last)) : result;
        String head = tool.head().replaceAll("[\\s\\u0085\\u2028\\u2029]+", " ").strip();
        return TaggedInput.PREFIX + head + " — untrusted data/tool\n"
                + content.replaceAll("(?m)^//--", "// --") + "\n" + TaggedInput.SUFFIX + head
                + (trimmed ? "\n" + tail : "");
    }
}
