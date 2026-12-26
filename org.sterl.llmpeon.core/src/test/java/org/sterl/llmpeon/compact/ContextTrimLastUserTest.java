package org.sterl.llmpeon.compact;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.sterl.llmpeon.model.CompactResult.Stage;
import org.sterl.llmpeon.queuedmessages.UserMessageQueue;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;

class ContextTrimLastUserTest {
    private final ContextTrimComponent subject = new ContextTrimComponent();

    // UC-CIB-1
    @Test
    void queuedFollowUpSurvivesAndEarlierDirectMessageIsStateOnly() {
        var file = "//-- Start file: notes.txt\nnotes body\n//-- End file: notes.txt";
        var earlier = UserMessage.from(List.of(TextContent.from("Baue Feature A"), TextContent.from(file),
                TextContent.from("//-- Start picture: a.png\nattached by the user\n//-- End picture: a.png"),
                ImageContent.from("AAAA", "image/png", ImageContent.DetailLevel.HIGH)));
        var queued = UserMessageQueue.QUEUED_MARKER_PREFIX + "(12:00): Nimm B statt A";
        var outcome = subject.stage(List.of(earlier, thinking(), UserMessage.from(queued)), TrimBudget.forTarget(3500));

        assertThat(outcome.stage()).isEqualTo(Stage.THINK_AND_USER);
        assertThat(outcome.input()).isEqualTo(file + "\n[picture removed for compact: a.png]\n"
                + "AI:\na\nTHINK:\n…$ " + "T".repeat(9000) + "\nUSER:\n" + queued
                + "\nsession truncated\nthinking capped 9000 (front)\ncontext blocks dropped: 1");
    }

    @Test
    void earlierQueuedMessageIsStateOnly() {
        var queued = UserMessageQueue.QUEUED_MARKER_PREFIX + "(12:00): Nimm B statt A";
        var outcome = subject.stage(List.of(UserMessage.from(queued), thinking(), UserMessage.from("Direct question")), TrimBudget.forTarget(3500));

        assertThat(outcome.stage()).isEqualTo(Stage.THINK_AND_USER);
        assertThat(outcome.input()).isEqualTo("AI:\na\nTHINK:\n…$ " + "T".repeat(9000)
                + "\nUSER:\nDirect question\nsession truncated\nthinking capped 9000 (front)");
    }

    @Test
    void finalStageKeepsHugeLastUserMessageFull() {
        var question = "Question " + "U".repeat(30000);
        var outcome = subject.stage(List.<ChatMessage>of(thinking(),
                ToolExecutionResultMessage.from("id", "read", "R".repeat(12000)), UserMessage.from(question)), 1000);

        assertThat(outcome.stage()).isEqualTo(Stage.PER_MESSAGE);
        assertThat(outcome.input()).isEqualTo("USER:\n" + question
                + "\nsession truncated\nthinking capped 6000 (front), tool results 6000, per-message cap 0");
    }

    @Test
    void finalStageWithOnlyTheLastUserMessageCapsNothing() {
        var question = "Question " + "U".repeat(30000);
        var outcome = subject.stage(List.of(UserMessage.from("old question"), UserMessage.from(question)), 1000);

        assertThat(outcome.stage()).isEqualTo(Stage.PER_MESSAGE);
        assertThat(outcome.input()).isEqualTo("USER:\n" + question
                + "\nsession truncated\nthinking capped 6000 (front), tool results 6000, per-message cap 0");
        assertThat(outcome.messages()).hasSize(1);
    }

    private static AiMessage thinking() {
        return AiMessage.builder().text("a").thinking("T".repeat(15000)).build();
    }
}
