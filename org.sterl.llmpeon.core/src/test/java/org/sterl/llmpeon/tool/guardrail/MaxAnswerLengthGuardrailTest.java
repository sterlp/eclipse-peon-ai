package org.sterl.llmpeon.tool.guardrail;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.sterl.llmpeon.shared.OutputTrim;

class MaxAnswerLengthGuardrailTest {
    private final MaxAnswerLengthGuardrail guardrail = new MaxAnswerLengthGuardrail(1000);

    // UC-TG-1
    @Test
    void longResultIsTrimmedWithNote() {
        assertTrimmed("start\n" + "x".repeat(2989) + "\nend!");
    }

    // UC-TG-1
    @Test
    void singleLongLineIsTrimmedHeadAndTail() {
        assertTrimmed("start" + "x".repeat(2991) + "end!");
    }

    private void assertTrimmed(String original) {
        assertThat(original).hasSize(3000);
        var result = guardrail.apply(null, original);
        var note = "(result trimmed: original 3000 chars, shown 1000 — limit your result)";
        assertThat(result).isEqualTo(OutputTrim.trimText(original, 1000) + "\n" + note);
        assertThat(result.substring(0, result.length() - note.length() - 1))
                .hasSize(1000).startsWith("start").endsWith("end!");
    }

    // UC-TG-2
    @Test
    void shortResultIsUntouched() {
        var original = "x".repeat(1000);
        assertThat(guardrail.apply(null, original)).isSameAs(original);
        assertThat(guardrail.apply(null, original + "y"))
                .endsWith("(result trimmed: original 1001 chars, shown 1000 — limit your result)");
    }

    @Test
    void tinyBudgetKeepsPrefixWithoutMarker() {
        assertThat(OutputTrim.trimText("abcdef", 2)).isEqualTo("ab");
        assertThat(new MaxAnswerLengthGuardrail(2).apply(null, "abcdef"))
                .isEqualTo("ab\n(result trimmed: original 6 chars, shown 2 — limit your result)");
    }
}
