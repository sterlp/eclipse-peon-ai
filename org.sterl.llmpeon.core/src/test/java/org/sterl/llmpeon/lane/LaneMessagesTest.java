package org.sterl.llmpeon.lane;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.sterl.llmpeon.agent.model.UserInput;

class LaneMessagesTest {
    private final RecordingDirectory directory = new RecordingDirectory();
    private final LaneMessages messages = new LaneMessages(directory);

    @Test
    void nullSenderIsRefused() {
        assertThatThrownBy(() -> messages.send(null, "alpha", "beta", "text"))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("senderId must not be blank");
    }

    @Test
    void blankSenderIsRefused() {
        assertThatThrownBy(() -> messages.send("  ", "alpha", "beta", "text"))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("senderId must not be blank");
    }

    @Test
    void nullTextIsRefused() {
        assertThatThrownBy(() -> messages.send("id", "alpha", "beta", null))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("text must not be blank");
    }

    @Test
    void blankTextIsRefused() {
        assertThatThrownBy(() -> messages.send("id", "alpha", "beta", "  "))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("text must not be blank");
    }

    @Test
    void emptyDirectoryReturnsEmptyString() {
        assertThat(messages.list()).isEqualTo("");
    }

    @Test
    void sendDelegatesNamedAdmissionWithoutListing() {
        directory.rejectListing = true;
        assertThat(messages.send("sender-id", "alpha", "target-x", "hello")).isEqualTo("ok");
        assertThat(directory.senderId).isEqualTo("sender-id");
        assertThat(directory.targetName).isEqualTo("target-x");
    }

    @Test
    void senderLaneIsEmbeddedInTheCodecFormat() {
        messages.send("id", "alpha", "beta", "hello");
        assertThat(LaneMessageCodec.parsePart(directory.input.text()))
                .hasValue(new LaneMessageCodec.Parsed("alpha", "hello"));
        assertThat(directory.input.attachments()).isEmpty();
    }

    @Test
    void listFormatsEveryStateLowercase() {
        directory.entries = List.of(
                new LaneDirectory.Lane("1", "alpha", Path.of("alpha/docs/index.md"), LaneDirectory.Status.BUSY, 1),
                new LaneDirectory.Lane("2", "beta", Path.of("beta/docs/index.md"), LaneDirectory.Status.IDLE, 0),
                new LaneDirectory.Lane("3", "gamma", Path.of("gamma/docs/index.md"), LaneDirectory.Status.FETCHING, 0),
                new LaneDirectory.Lane("4", "delta", Path.of("delta/docs/index.md"), LaneDirectory.Status.ERROR, 0));
        assertThat(messages.list()).isEqualTo("alpha - alpha/docs/index.md -- status: busy\n"
                + "beta - beta/docs/index.md -- status: idle\n"
                + "gamma - gamma/docs/index.md -- status: fetching\n"
                + "delta - delta/docs/index.md -- status: error\n");
    }

    private static final class RecordingDirectory implements LaneDirectory {
        private List<Lane> entries = List.of();
        private boolean rejectListing;
        private String senderId;
        private String targetName;
        private UserInput input;

        @Override
        public List<Lane> lanes() {
            if (rejectListing) throw new AssertionError("send must not call lanes()");
            return entries;
        }

        @Override
        public void admit(String senderId, String targetName, UserInput input) {
            this.senderId = senderId;
            this.targetName = targetName;
            this.input = input;
        }
    }
}
