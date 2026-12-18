package org.sterl.llmpeon.tool.guardrail;

import java.util.List;

public final class GuardrailService {
    private final List<ToolGuardrail> guardrails;

    public GuardrailService(List<ToolGuardrail> guardrails) {
        this.guardrails = List.copyOf(guardrails);
    }

    public static GuardrailService standard(int maxChars) {
        return new GuardrailService(List.of(new MaxAnswerLengthGuardrail(maxChars), new UntrustedToolGuardrail()));
    }

    public String apply(ToolView tool, String result) {
        for (var guardrail : guardrails) result = guardrail.apply(tool, result);
        return result;
    }
}
