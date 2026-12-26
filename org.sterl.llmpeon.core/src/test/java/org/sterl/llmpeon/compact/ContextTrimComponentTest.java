package org.sterl.llmpeon.compact;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.sterl.llmpeon.agent.model.ContextInput;
import org.sterl.llmpeon.agent.model.TaggedInput;
import org.sterl.llmpeon.agent.model.TextAttachment;
import org.sterl.llmpeon.model.CompactResult.Stage;
import org.sterl.llmpeon.shared.ChatMessageUtil;
import org.sterl.llmpeon.shared.Picture;
import org.sterl.llmpeon.shared.PictureFixtures;
import org.sterl.llmpeon.tool.ToolService;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;

/**
 * Pure staging tests of the compact input (R-CIB-1…5, org.sterl.llmpeon.core/docs/compact.md §BDD) — no agent, no LLM.
 * Budgets are tokens (chars/3 estimator), fixture sizes are chosen so exactly one stage wins.
 */
class ContextTrimComponentTest {

    private final ContextTrimComponent subject = new ContextTrimComponent();


    // ---------- budget off / under budget ----------

    @Test
    void zeroBudgetMeansNoCap() {
        // GIVEN — a history with a 20k-char thinking block and a 5k-char tool result
        var messages = List.<ChatMessage>of(ai("done", "T".repeat(20000)), toolResult("read", "y".repeat(5000)), user("q"));

        // WHEN — the budget is off (≤ 0)
        var outcome = subject.stage(messages, 0);

        // THEN — nothing is capped or dropped, no disclosure (R-CIB-1)
        assertThat(outcome.stage()).isEqualTo(Stage.NONE);
        assertThat(outcome.input()).contains("T".repeat(20000)).contains("y".repeat(5000));
        assertThat(outcome.input()).doesNotContain(ChatMessageUtil.THINK_FRONT_CAP_ANCHOR);
        assertThat(outcome.input()).doesNotContain("session truncated");
    }

    @Test
    void underBudget_nothingIsTruncated() {
        // GIVEN — 10k thinking + 8k tool result, plenty of budget
        var messages = List.<ChatMessage>of(ai("done", "T".repeat(10000)), toolResult("read", "y".repeat(8000)));

        // WHEN
        var outcome = subject.stage(messages, 100000);

        // THEN — every message is fully present, thinking unanchored
        assertThat(outcome.stage()).isEqualTo(Stage.NONE);
        assertThat(outcome.input()).contains("T".repeat(10000)).contains("y".repeat(8000));
        assertThat(outcome.input()).doesNotContain(ChatMessageUtil.THINK_FRONT_CAP_ANCHOR);
        assertThat(outcome.estimateAfter()).isLessThanOrEqualTo(100000);
    }

    @Test
    void underBudget_noDisclosure() {
        // GIVEN — nothing exceeds the budget
        var messages = List.<ChatMessage>of(ai("done", "T".repeat(10000)));

        // WHEN
        var outcome = subject.stage(messages, 100000);

        // THEN — no "session truncated" hint (R-CIB-5: nicht gekürzt → kein Hinweis)
        assertThat(outcome.stage()).isEqualTo(Stage.NONE);
        assertThat(outcome.input()).doesNotContain("session truncated");
    }

    // ---------- stage 1 ----------

    @Test
    void stage1_capsThinkingTo9000KeepingTheEnd() {
        // GIVEN — 30k-char thinking whose END carries the conclusion, budget only fits stage 1
        var thinking = "H".repeat(30000) + "CONCLUSION";
        var messages = List.<ChatMessage>of(ai("result", thinking));

        // WHEN
        var outcome = subject.stage(messages, TrimBudget.forTarget(3200));

        // THEN — thinking is front-capped at 9000: the anchor marks the dropped head, the end stays
        assertThat(outcome.stage()).isEqualTo(Stage.THINK_AND_USER);
        assertThat(outcome.input()).contains(ChatMessageUtil.THINK_PREFIX + ChatMessageUtil.THINK_FRONT_CAP_ANCHOR);
        assertThat(outcome.input()).contains("CONCLUSION");
        assertThat(outcome.input()).doesNotContain("H".repeat(20000));
        assertThat(outcome.estimateAfter()).isLessThanOrEqualTo(3200);
    }

    @Test
    void stage1_keepsOnlyLastRealUserMessageFull() {
        // GIVEN — an old and a current real user question, budget only fits stage 1
        var messages = List.<ChatMessage>of(
                user("old-question " + "A".repeat(2000)),
                ai("a1"),
                user("current-question " + "B".repeat(2000)),
                ai("a2", "T".repeat(15000)));

        // WHEN
        var outcome = subject.stage(messages, TrimBudget.forTarget(4000));

        // THEN — the last real user message stays full, the earlier one is dropped (state-only, no state)
        assertThat(outcome.stage()).isEqualTo(Stage.THINK_AND_USER);
        assertThat(outcome.input()).contains("B".repeat(2000));
        assertThat(outcome.input()).doesNotContain("old-question");
    }

    @Test
    void stage1_earlierUserMessagesRenderStateOnly() {
        // GIVEN — an earlier user message with a turn-context item FIRST and the real text LAST,
        // plus a later real user message (so the earlier one is NOT the last real user)
        var earlier = UserMessage.from(List.of(
                TextContent.from(new TextAttachment("Foo.java", "FILE: /src/Foo.java").toString()),
                TextContent.from("please fix the bug")));
        var messages = List.<ChatMessage>of(earlier, ai("ok", "T".repeat(15000)), user("current question"));

        // WHEN
        var outcome = subject.stage(messages, TrimBudget.forTarget(3200));

        // THEN — only the state (context item) of the earlier message survives, its real text is dropped
        assertThat(outcome.stage()).isEqualTo(Stage.THINK_AND_USER);
        assertThat(outcome.input()).contains("FILE: /src/Foo.java");
        assertThat(outcome.input()).doesNotContain("please fix the bug");
    }

    @Test
    void stage1_hintIsNeverTreatedAsRealUserText() {
        // GIVEN — the LAST user message is the COMPACT_HINT, an earlier one is real user text
        var messages = List.<ChatMessage>of(
                user("real question " + "D".repeat(1000)),
                ai("ok", "T".repeat(15000)),
                user(ToolService.COMPACT_HINT + " (now)"));

        // WHEN
        var outcome = subject.stage(messages, TrimBudget.forTarget(3500));

        // THEN — the hint is state (constant exclusion), the earlier real message is the full one
        assertThat(outcome.stage()).isEqualTo(Stage.THINK_AND_USER);
        assertThat(outcome.input()).contains("D".repeat(1000));
        assertThat(outcome.input()).doesNotContain("CONTEXT LIMIT WARNING");
    }

    @Test
    void stage1_noUserMessageWithRealText_noUserReduction() {
        // GIVEN — only AI + tool messages, no user message at all
        var messages = List.<ChatMessage>of(ai("a1", "T".repeat(15000)), toolResult("read", "y".repeat(3000)));

        // WHEN
        var outcome = subject.stage(messages, TrimBudget.forTarget(4200));

        // THEN — stage 1 runs without a user reduction target; AI text and (uncapped) tools stay full
        assertThat(outcome.stage()).isEqualTo(Stage.THINK_AND_USER);
        assertThat(outcome.input()).contains("a1").contains("y".repeat(3000));
    }

    // ---------- stage 2 ----------

    @Test
    void stage2_capsToolResultsToolArgumentsAndThinkingTo6000() {
        // GIVEN — 12k thinking + 12k tool arguments + 12k tool result; stage 1 (tools uncapped)
        // is still over budget, stage 2 (all three at 6000) fits
        var messages = List.<ChatMessage>of(
                AiMessage.builder()
                        .text("a")
                        .thinking("T".repeat(12000))
                        .toolExecutionRequests(List.of(
                                ToolExecutionRequest.builder().id("1").name("write").arguments("A".repeat(12000)).build()))
                        .build(),
                toolResult("write", "R".repeat(12000)));

        // WHEN
        var outcome = subject.stage(messages, TrimBudget.forTarget(7000));

        // THEN — thinking, tool arguments and tool results are all capped at 6000 (R-CIB-4.3, F3)
        assertThat(outcome.stage()).isEqualTo(Stage.TOOL_RESULTS);
        assertThat(outcome.input()).contains("T".repeat(5000)).doesNotContain("T".repeat(12000));
        assertThat(outcome.input()).contains("A".repeat(6000)).doesNotContain("A".repeat(6001));
        assertThat(outcome.input()).contains("R".repeat(6000)).doesNotContain("R".repeat(6001));
        assertThat(outcome.estimateAfter()).isLessThanOrEqualTo(7000);
    }

    // ---------- final stage ----------

    @Test
    void finalStage_capsOtherMessagesToRestTokensTimes3OverNMinusOne() {
        // GIVEN — three messages, none of the earlier stages fits a 1000-token budget
        var messages = List.<ChatMessage>of(ai("a", "T".repeat(12000)), toolResult("write", "R".repeat(12000)),
                user("q " + "U".repeat(600)));

        // WHEN
        var outcome = subject.stage(messages, TrimBudget.forTarget(1000));

        // THEN — restTokens×3/(n−1) caps the other renders; the last user stays full.
        // The smaller user fixture leaves room for the content heads.
        // Stage 2 alone would leave 6000-char runs.
        assertThat(outcome.stage()).isEqualTo(Stage.PER_MESSAGE);
        assertThat(outcome.input()).doesNotContain("T".repeat(2000)).doesNotContain("R".repeat(2000)).contains("U".repeat(600));
        assertThat(outcome.input()).contains("T".repeat(900)).contains("TOOL RESULT:").contains("USER:\nq U");
    }

    @Test
    void finalStage_estimateStaysWithinBudget_guaranteed() {
        // GIVEN — fixtures and budgets where only the final stage can fit
        var multi = List.<ChatMessage>of(ai("a", "T".repeat(12000)), toolResult("write", "R".repeat(12000)),
                user("q"));
        var single = List.<ChatMessage>of(toolResult("big", "Z".repeat(50000)));

        // WHEN/THEN — for every budget the final estimate never exceeds it (R-CIB-4.4 termination
        // guarantee; mutation of the ×3 inverse (e.g. back to ×7/2) must turn this red)
        for (var budget : List.of(100, 500, 1000, 4000)) {
            var outcome = subject.stage(multi, TrimBudget.forTarget(budget));
            assertThat(outcome.stage()).as("multi, budget %d".formatted(budget)).isEqualTo(Stage.PER_MESSAGE);
            assertThat(outcome.estimateAfter()).as("multi, budget %d".formatted(budget))
                    .isLessThanOrEqualTo(budget);
        }
        for (var budget : List.of(100, 500, 1000)) {
            var outcome = subject.stage(single, TrimBudget.forTarget(budget));
            assertThat(outcome.stage()).as("single, budget %d".formatted(budget)).isEqualTo(Stage.PER_MESSAGE);
            assertThat(outcome.estimateAfter()).as("single, budget %d".formatted(budget))
                    .isLessThanOrEqualTo(budget);
        }
    }

    @Test
    void finalStage_singleMessageLargerThanBudget_stillCompacts() {
        // GIVEN — one 50k-char tool result, budget 500 tokens
        var messages = List.<ChatMessage>of(toolResult("big", "Z".repeat(50000)));

        // WHEN
        var outcome = subject.stage(messages, TrimBudget.forTarget(500));

        // THEN — the message is capped, the compact still delivers
        assertThat(outcome.stage()).isEqualTo(Stage.PER_MESSAGE);
        assertThat(outcome.input()).isNotBlank();
        assertThat(outcome.droppedChars()).isPositive();
        assertThat(outcome.estimateAfter()).isLessThanOrEqualTo(500);
    }

    // ---------- dedup ----------

    @Test
    void dedup_keepsFirstOfIdenticalMessages() {
        // GIVEN — the same tool result twice (LLM hang), under budget
        var messages = List.<ChatMessage>of(toolResult("read", "SAME-CONTENT"), toolResult("read", "SAME-CONTENT"), user("q"));

        // WHEN
        var outcome = subject.stage(messages, 100000);

        // THEN — keep-first on the uncapped renders, the duplicate is counted
        assertThat(outcome.stage()).isEqualTo(Stage.NONE);
        assertThat(countOccurrences(outcome.input(), "SAME-CONTENT")).isEqualTo(1);
        assertThat(outcome.duplicatesCollapsed()).isEqualTo(1);
        assertThat(outcome.input()).contains("duplicates collapsed: 1");
    }

    @Test
    void dedup_doesNotCollapseDifferentMessagesWithEqualHead() {
        // GIVEN — two different tool results sharing a 5-char head (substring dedup would collapse them)
        var messages = List.<ChatMessage>of(toolResult("read", "HEAD-" + "A".repeat(100)),
                toolResult("read", "HEAD-" + "B".repeat(100)));

        // WHEN
        var outcome = subject.stage(messages, 100000);

        // THEN — full-render dedup keeps both (R-CIB-2)
        assertThat(outcome.duplicatesCollapsed()).isZero();
        assertThat(outcome.input()).contains("A".repeat(100)).contains("B".repeat(100));
        assertThat(outcome.input()).doesNotContain("session truncated");
    }

    @Test
    void dedupOnly_disclosesDuplicatesCollapsed() {
        // GIVEN — five identical tool results, under budget (dedup alone brings it down)
        var messages = new ArrayList<ChatMessage>();
        for (var i = 0; i < 5; i++) messages.add(toolResult("read", "SAME"));
        messages.add(user("q"));

        // WHEN
        var outcome = subject.stage(messages, 100000);

        // THEN — the collapse is disclosed, not silent (F4)
        assertThat(outcome.stage()).isEqualTo(Stage.NONE);
        assertThat(outcome.estimateAfter()).isLessThanOrEqualTo(100000);
        assertThat(outcome.input()).contains("session truncated").contains("duplicates collapsed: 4");
    }

    // ---------- disclosure ----------

    @Test
    void disclosure_appendedOnceAtEnd_whenCapped() {
        // GIVEN — stage 1 kicks in (15k thinking, budget 3200)
        var messages = List.<ChatMessage>of(ai("a", "T".repeat(15000)));

        // WHEN
        var outcome = subject.stage(messages, TrimBudget.forTarget(3200));

        // THEN — "session truncated" + one caps line, exactly once, at the input end (R-CIB-5);
        // no per-message "(trimmed)" tags in compact mode
        var nl = System.lineSeparator();
        assertThat(countOccurrences(outcome.input(), "session truncated")).isEqualTo(1);
        assertThat(countOccurrences(outcome.input(), ChatMessageUtil.THINK_FRONT_CAP_ANCHOR)).isEqualTo(1);
        assertThat(outcome.input()).endsWith("session truncated" + nl + "thinking capped 9000 (front)");
        assertThat(outcome.input()).doesNotContain("(trimmed)");
    }

    // ---------- reinsert markers (R-CC-9) ----------

    @Test
    void reinsertedSummaryAndMarkerAreStateNeverRealUserText() {
        // GIVEN — a RELOAD shape: a history line read back from the store, marker alone in its
        // UserMessage (the pre-ADR-0076 form — production now writes marker + summary as the last
        // content of one message, see the test below; both must stay state)
        var messages = List.<ChatMessage>of(
                user(CompactConstants.REINSERT_MARKER + " summary text here"),
                ai("summary"),
                user("later question " + "E".repeat(2000)),
                ai("a", "T".repeat(15000)));

        // WHEN
        var outcome = subject.stage(messages, TrimBudget.forTarget(4000));

        // THEN — the reinsert marker message is state (constant exclusion), the later question is the
        // full last real user message
        assertThat(outcome.stage()).isEqualTo(Stage.THINK_AND_USER);
        assertThat(outcome.input()).contains("E".repeat(2000));
        assertThat(outcome.input()).doesNotContain("summary text here");
    }

    @Test
    void reseededMarkerBlockIsStateAndDropsItsSummaryWhenStaged() {
        // GIVEN — the PRODUCTION re-seed shape (ADR-0076): turn-context text, then the marker block
        // (marker + lineSeparators + summary) as the LAST TextContent of that one UserMessage
        var nl = System.lineSeparator();
        var messages = List.<ChatMessage>of(
                UserMessage.from(List.of(
                        TextContent.from(new TextAttachment("rules.md", "project rule: keep it small").toString()),
                        TextContent.from(CompactConstants.REINSERT_MARKER + nl + nl + "OLD SUMMARY THAT MUST GO"))),
                ai("a", "T".repeat(15000)));

        // WHEN
        var outcome = subject.stage(messages, TrimBudget.forTarget(4000));

        // THEN — the re-seed never claims the last-real-user slot, so its marker block (and with it
        // the old summary) falls out of the staged input while the context text stays (R-CC-9)
        assertThat(outcome.stage()).isEqualTo(Stage.THINK_AND_USER);
        assertThat(outcome.input()).doesNotContain("OLD SUMMARY THAT MUST GO");
        assertThat(outcome.input()).doesNotContain(CompactConstants.REINSERT_MARKER);
        assertThat(outcome.input()).contains("project rule: keep it small");
    }

    // ---------- R-TR-9: pure context blocks drop before the compact input ----------

    // R-TR-9
    @Test
    void pureContextBlockIsDroppedAndCounted() {
        // GIVEN — a user message with a pure context block and the real text as separate TextContents
        var nl = System.lineSeparator();
        var block = TaggedInput.PREFIX + "context: x" + nl + "block-body" + nl + TaggedInput.SUFFIX + "context: x";
        var messages = List.<ChatMessage>of(
                UserMessage.from(List.of(TextContent.from(block), TextContent.from("fix it"))),
                ai("ok"));

        // WHEN
        var outcome = subject.stage(messages, 100000);

        // THEN — the block flew out before the compact input (count-only disclosure, R-TR-9):
        // gone from the input, the real text stays full, K = 1 is named
        assertThat(outcome.input()).doesNotContain(TaggedInput.PREFIX).doesNotContain("block-body");
        assertThat(outcome.input()).contains("USER:" + nl + "fix it");
        assertThat(outcome.contextBlocksDropped()).isEqualTo(1);
        assertThat(outcome.input()).endsWith("session truncated" + nl + "context blocks dropped: 1");
    }

    // R-TR-9
    @Test
    void droppedBlocksDisclosedEvenBudgetOff() {
        // GIVEN — the budget is off (≤ 0) and one pure context block
        var nl = System.lineSeparator();
        var block = TaggedInput.PREFIX + "context: y" + nl + "y-body" + nl + TaggedInput.SUFFIX + "context: y";
        var messages = List.<ChatMessage>of(UserMessage.from(block), user("q"));

        // WHEN
        var outcome = subject.stage(messages, 0);

        // THEN — the drop is a filter, not a cap (R-CIB-1 "never truncate" stays for capping):
        // named even with the budget off
        assertThat(outcome.stage()).isEqualTo(Stage.NONE);
        assertThat(outcome.input()).contains("USER:" + nl + "q").doesNotContain("y-body");
        assertThat(outcome.contextBlocksDropped()).isEqualTo(1);
        assertThat(outcome.input()).contains("context blocks dropped: 1");
    }

    // R-TR-2
    @Test
    void embeddedBlockInToolResultIsNotDropped() {
        // GIVEN — a tool result whose text is a sender line plus an embedded tagged block
        var nl = System.lineSeparator();
        var block = TaggedInput.PREFIX + "async" + nl + "async-body" + nl + TaggedInput.SUFFIX + "async";
        var messages = List.<ChatMessage>of(toolResult("shell", "sender-line" + nl + block), user("q"));

        // WHEN
        var outcome = subject.stage(messages, 100000);

        // THEN — the tool result is not a pure block (the first line decides, R-TR-2): it stays whole
        assertThat(outcome.contextBlocksDropped()).isZero();
        assertThat(outcome.input()).contains("TOOL RESULT:").contains("sender-line")
                .contains(TaggedInput.SUFFIX + "async");
    }

    // R-TR-7
    @Test
    void classificationRunsOnTagPrefixes_notInstanceof() {
        // GIVEN — a tool result beyond the stage-2 cap; the budget forces stage 2
        var nl = System.lineSeparator();
        var messages = List.<ChatMessage>of(toolResult("write", "R".repeat(9000)), user("q"));

        // WHEN
        var outcome = subject.stage(messages, TrimBudget.forTarget(2500));

        // THEN — the block is classified by its TOOL RESULT: prefix (no instanceof, R-TR-7):
        // the header survives, the body after the "result:\n" marker is head-capped at 6000
        assertThat(outcome.stage()).isEqualTo(Stage.TOOL_RESULTS);
        assertThat(outcome.input()).contains("TOOL RESULT:" + nl + "tool name: write" + nl + "result:" + nl + "R".repeat(6000));
        assertThat(outcome.input()).doesNotContain("R".repeat(6001));
    }

    // R-TR-9
    @Test
    void perMessageStage_sizesCapAgainstKLine_staysWithinBudget() {
        // GIVEN — a pure context block and a 12k tool result; stage 1 (4k tokens) and stage 2
        // (2k tokens) both exceed the 1500-token budget, so the per-message stage wins
        var block = new ContextInput("codegraph peon-ai #a1b2", "cg-body").toString();
        var messages = List.<ChatMessage>of(UserMessage.from(block), toolResult("codegraph", "R".repeat(12000)));

        // WHEN
        var outcome = subject.stage(messages, TrimBudget.forTarget(1500));

        // THEN — the block is gone from the input, K is disclosed on its own line, and the cap is
        // sized against that line (R-CIB-4.4 fixed point): estimate never exceeds the budget
        // (mutation: drop the K line from the perMessageCap disclosure → estimate 1509 > 1500)
        assertThat(outcome.stage()).isEqualTo(Stage.PER_MESSAGE);
        assertThat(outcome.contextBlocksDropped()).isEqualTo(1);
        assertThat(outcome.input()).doesNotContain("cg-body").doesNotContain(TaggedInput.PREFIX);
        assertThat(outcome.input()).endsWith("context blocks dropped: 1");
        assertThat(outcome.estimateAfter()).isLessThanOrEqualTo(1500);
    }


    // UC-TR-1
    @Test
    void onlyContextBlocksAreDropped() {
        var context = "//-- Start context: memory\nmemory body\n//-- End context: memory";
        var queued = "//-- Start queued_user_message\nbitte auch die Tests\n//-- End queued_user_message";
        var file = "//-- Start file: notes.txt\nnotes body\n//-- End file: notes.txt";
        var outcome = subject.stage(List.of(UserMessage.from(context), UserMessage.from(queued), UserMessage.from(file)), 0);
        assertThat(outcome.input()).isEqualTo(queued + "\n" + file + "\nsession truncated\ncontext blocks dropped: 1");
        assertThat(outcome.contextBlocksDropped()).isEqualTo(1);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"queued_user_message", "async result: Plan"})
    void harnessBlocksStay(String head) {
        var block = TaggedInput.PREFIX + head + "\nretained body\n" + TaggedInput.SUFFIX + head;
        var outcome = subject.stage(List.of(UserMessage.from(block)), 0);
        assertThat(outcome.input()).isEqualTo(block);
        assertThat(outcome.contextBlocksDropped()).isZero();
    }

    // ---------- helpers ----------

    /** System messages never enter the compact input (their SYSTEM: block is dropped silent, ADR-0030). */
    @Test
    void systemMessagesNeverEnterTheStaging() {
        // GIVEN — a system message plus a user message
        var messages = List.<ChatMessage>of(SystemMessage.systemMessage("STATIC PROMPT"), user("q"));

        // WHEN
        var outcome = subject.stage(messages, 100000);

        // THEN — the system message is absent from the input
        assertThat(outcome.input()).doesNotContain("STATIC PROMPT");
        assertThat(outcome.input()).contains("q");
    }

    /** The picture message is harness state, never "the last real user message" (R-RP-4, architecture Fallstrick). */
    @Test
    void pictureMessageDoesNotStealTheLastRealUserSlot() {
        // GIVEN — the real question, a long thinking turn and a picture message after it; budget fits stage 1
        var picture = PictureFixtures.of(new Picture("/work/a.png", "image/png", "AAAA", 4, 4));
        var messages = List.<ChatMessage>of(user("real-question " + "B".repeat(2000)), ai("a", "T".repeat(15000)), picture);

        // WHEN
        var outcome = subject.stage(messages, TrimBudget.forTarget(4000));

        // THEN
        assertThat(outcome.stage()).isEqualTo(Stage.THINK_AND_USER);
        assertThat(outcome.input()).contains("B".repeat(2000));
    }

    // UC-RP-5
    @Test
    void picturePlaceholdersSurviveTheStageCut() {
        // GIVEN — same shape, two pictures; the budget forces stage 1 (state-only render of earlier user messages)
        var a = PictureFixtures.of(new Picture("/work/a.png", "image/png", "AAAA", 4, 4));
        var b = PictureFixtures.of(new Picture("/work/b.png", "image/png", "BBBB", 4, 4));
        var messages = List.<ChatMessage>of(user("real-question " + "B".repeat(2000)), ai("a", "T".repeat(15000)), a, b);

        // WHEN
        var outcome = subject.stage(messages, TrimBudget.forTarget(4000));

        // THEN — both placeholders reach the summary input, the question stays
        assertThat(outcome.stage()).isEqualTo(Stage.THINK_AND_USER);
        assertThat(outcome.input())
                .contains("[picture removed for compact: /work/a.png]")
                .contains("[picture removed for compact: /work/b.png]")
                .contains("B".repeat(2000));
    }


    private static UserMessage user(String text) {
        return UserMessage.from(text);
    }

    private static AiMessage ai(String text, String thinking) {
        return AiMessage.builder().text(text).thinking(thinking).build();
    }

    private static AiMessage ai(String text) {
        return AiMessage.from(text);
    }

    private static ToolExecutionResultMessage toolResult(String toolName, String text) {
        return ToolExecutionResultMessage.from("id", toolName, text);
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        for (var i = haystack.indexOf(needle); i >= 0; i = haystack.indexOf(needle, i + needle.length())) count++;
        return count;
    }
}
