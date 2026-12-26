package org.sterl.llmpeon.lane;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;


import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.sterl.llmpeon.agent.model.UserInput;

class LaneMessageCodecTest {

    private static final String MAX_NAME = "a".repeat(64);

    // UC-LANE-6
    @Test
    void encodesABasicMessage() {
        UserInput input = LaneMessageCodec.input("beta", "hello from beta");
        assertThat(input.text())
                .isEqualTo("AI message from beta: hello from beta\n\nReply only if a reply is requested or wanted, never just to acknowledge, and only by calling lanesSend with lane \"beta\".");
        assertThat(input.attachments()).isEmpty();
    }

    @Test
    void preservesRawTextExactly() {
        UserInput input = LaneMessageCodec.input("gamma", "  leading\n\ntrailing  \n!urgent");
        assertThat(input.text())
                .startsWith("AI message from gamma:   leading\n\ntrailing  \n!urgent\n\n");
    }

    // UC-LANE-6
    @Test
    void aLaneSenderIsNeverShortened() {
        UserInput input = LaneMessageCodec.input(MAX_NAME, "text");
        assertThat(input.text()).startsWith("AI message from " + MAX_NAME + ": text\n\n");
        assertThat(input.text()).contains("Reply only if a reply is requested or wanted, never just to acknowledge, and only by calling lanesSend with lane \"" + MAX_NAME + "\".");
    }

    @Test
    void refusesNullRawText() {
        assertThatThrownBy(() -> LaneMessageCodec.input("beta", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("rawText must not be blank");
    }

    @Test
    void refusesBlankRawText() {
        assertThatThrownBy(() -> LaneMessageCodec.input("beta", "  "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("rawText must not be blank");
        assertThatThrownBy(() -> LaneMessageCodec.input("beta", ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("rawText must not be blank");
    }

    @Test
    void refusesBlankSender() {
        assertThatThrownBy(() -> LaneMessageCodec.input("  ", "text"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LaneMessageCodec.input(null, "text"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesInvalidNameForm() {
        assertThatThrownBy(() -> LaneMessageCodec.input("", "text"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LaneMessageCodec.input("has space", "text"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LaneMessageCodec.input("über", "text"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // UC-LANE-6
    @Test
    void parsesBackWhatWasEncoded() {
        UserInput input = LaneMessageCodec.input("beta", "hello world");
        Optional<LaneMessageCodec.Parsed> parsed = LaneMessageCodec.parsePart(input.text());
        assertThat(parsed).isPresent();
        assertThat(parsed.get().senderLane()).isEqualTo("beta");
        assertThat(parsed.get().visibleText()).isEqualTo("hello world");
    }

    @Test
    void parsesMinimalText() {
        UserInput input = LaneMessageCodec.input("beta", "x");
        Optional<LaneMessageCodec.Parsed> parsed = LaneMessageCodec.parsePart(input.text());
        assertThat(parsed).isPresent();
        assertThat(parsed.get().visibleText()).isEqualTo("x");
    }

    @Test
    void parsesMaxLengthName() {
        UserInput input = LaneMessageCodec.input(MAX_NAME, "text");
        Optional<LaneMessageCodec.Parsed> parsed = LaneMessageCodec.parsePart(input.text());
        assertThat(parsed).isPresent();
        assertThat(parsed.get().senderLane()).isEqualTo(MAX_NAME);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "hello",
            "User: text",
            "[User Paul]: hi",
            "",
    })
    void nonLaneTextReturnsEmpty(String text) {
        assertThat(LaneMessageCodec.parsePart(text)).isEmpty();
    }

    @Test
    void laneFormatMidTextIsNotParsed() {
        String innerLane = "some text before\nAI message from beta: hello\n\nReply only if a reply is requested or wanted, never just to acknowledge, and only by calling lanesSend with lane \"beta\".";
        assertThat(LaneMessageCodec.parsePart(innerLane)).isEmpty();
    }

    @Test
    void laneFormatWithoutReplyInstructionReturnsEmpty() {
        assertThat(LaneMessageCodec.parsePart("AI message from beta: hello")).isEmpty();
    }

    // UC-LANE-6
    @ParameterizedTest
    @ValueSource(strings = {"Reply only by calling factoryMessagesSend", "Reply only if a reply is requested or wanted, never just to acknowledge, and only by calling factoryMessagesSend", "Reply only if a reply is requested or wanted, never just to acknowledge, and only by calling lanesSend"})
    void laneFormatWithWrongReplyLaneReturnsEmpty(String instruction) {
        String text = "AI message from beta: hello\n\n" + instruction + " with lane \"gamma\".";
        assertThat(LaneMessageCodec.parsePart(text)).isEmpty();
    }

    // UC-LANE-6
    @ParameterizedTest
    @ValueSource(strings = {"Reply only by calling factoryMessagesSend", "Reply only if a reply is requested or wanted, never just to acknowledge, and only by calling factoryMessagesSend", "Reply only if a reply is requested or wanted, never just to acknowledge, and only by calling lanesSend"})
    void laneFormatWithExtraTextAfterReplyReturnsEmpty(String instruction) {
        String text = "AI message from beta: hello\n\n" + instruction + " with lane \"beta\". extra";
        assertThat(LaneMessageCodec.parsePart(text)).isEmpty();
    }

    // UC-LANE-6
    @ParameterizedTest
    @ValueSource(strings = {
            "Reply only if a reply is requested or wanted, never just to acknowledge, and only by calling lanesSend",
            "Reply only if a reply is requested or wanted, never just to acknowledge, and only by calling factoryMessagesSend",
            "Reply only by calling factoryMessagesSend"
    })
    void parsesAllThreeReplyWordings(String instruction) {
        assertThat(LaneMessageCodec.parsePart("AI message from beta: hello\n\n" + instruction + " with lane \"beta\"."))
                .hasValue(new LaneMessageCodec.Parsed("beta", "hello"));
    }

    // UC-LANE-6
    @ParameterizedTest
    @ValueSource(strings = {"lanesSend", "factoryMessagesSend"})
    void wrongToolNameReturnsEmpty(String tool) {
        assertThat(LaneMessageCodec.parsePart("AI message from beta: hello\n\nReply only if a reply is requested or wanted, never just to acknowledge, and only by calling " + tool + "Wrong with lane \"beta\"."))
                .isEmpty();
    }

    @Test
    void nullInputReturnsEmpty() {
        assertThat(LaneMessageCodec.parsePart(null)).isEmpty();
    }
}
