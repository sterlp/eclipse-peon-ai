package org.sterl.llmpeon.compact;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.sterl.llmpeon.model.CompactResult.Stage;

import dev.langchain4j.data.message.ToolExecutionResultMessage;

class ContextTrimReserveTest {
    private final ContextTrimComponent subject = new ContextTrimComponent();

    // UC-CIB-2
    @Test
    void truncatesToBudgetMinusReserve() {
        var outcome = subject.stage(historyWithTokens(60000), 64000);
        assertThat(outcome.estimateBefore()).isEqualTo(60000);
        assertThat(outcome.stage()).isEqualTo(Stage.TOOL_RESULTS);
        assertThat(outcome.estimateAfter()).isLessThanOrEqualTo(58000);
        assertThat(outcome.input()).endsWith("session truncated\nthinking capped 6000 (front), tool results 6000");
    }

    @Test
    void smallBudgetReserveIsHalfTheBudget() {
        var above = subject.stage(historyWithTokens(6000), 10000);
        var at = subject.stage(historyWithTokens(5000), 10000);
        assertThat(above.estimateBefore()).isEqualTo(6000);
        assertThat(above.stage()).isEqualTo(Stage.TOOL_RESULTS);
        assertThat(above.estimateAfter()).isLessThanOrEqualTo(5000);
        assertThat(at.estimateBefore()).isEqualTo(5000);
        assertThat(at.stage()).isEqualTo(Stage.NONE);
        assertThat(at.input()).doesNotContain("session truncated");
    }

    @Test
    void exactlyAtTargetIsNotTruncated() {
        var at = subject.stage(historyWithTokens(58000), 64000);
        var above = subject.stage(historyWithTokens(58001), 64000);
        assertThat(at.estimateBefore()).isEqualTo(58000);
        assertThat(at.stage()).isEqualTo(Stage.NONE);
        assertThat(at.input()).doesNotContain("session truncated");
        assertThat(above.estimateBefore()).isEqualTo(58001);
        assertThat(above.stage()).isEqualTo(Stage.TOOL_RESULTS);
        assertThat(above.input()).contains("session truncated");
    }

    @Test
    void reserveIsContinuousAt12000() {
        for (var pair : new int[][] {{11999, 6000}, {12000, 6000}, {12001, 6001}}) {
            int budget = pair[0];
            int target = pair[1];
            assertThat(subject.stage(historyWithTokens(target), budget).stage()).isEqualTo(Stage.NONE);
            assertThat(subject.stage(historyWithTokens(target + 1), budget).stage()).isEqualTo(Stage.TOOL_RESULTS);
        }
    }

    private List<dev.langchain4j.data.message.ChatMessage> historyWithTokens(int tokens) {
        var empty = ToolExecutionResultMessage.from("id", "read", "X");
        int overhead = subject.stage(List.of(empty), 0).input().length() - 1;
        return List.of(ToolExecutionResultMessage.from("id", "read", "R".repeat(tokens * 3 - overhead)));
    }
}
