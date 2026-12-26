package org.sterl.llmpeon.lane;

import java.util.Optional;
import java.util.regex.Pattern;

import org.sterl.llmpeon.agent.model.UserInput;

/** The text-only lane protocol; no queue, runtime or store (R-LANE-3). */
public final class LaneMessageCodec {

    public static final String PREFIX = "AI message from ";
    private static final String SEP = ": ";
    private static final String REPLY_TEXT = "\n\nReply only if a reply is requested or wanted, never just to acknowledge, and only by calling ";
    private static final String REPLY_INSTRUCTION = REPLY_TEXT + LanesTool.SEND + " with lane \"";
    // History compat: older persisted messages name the former factory tool.
    private static final String OLD_SEND = "factoryMessagesSend";
    private static final String OLD_REPLY_INSTRUCTION = REPLY_TEXT + OLD_SEND + " with lane \"";
    private static final String LEGACY_REPLY_INSTRUCTION = "\n\nReply only by calling " + OLD_SEND + " with lane \"";
    private static final String REPLY_CLOSE = "\".";
    private static final Pattern LANE_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");

    private LaneMessageCodec() {
    }

    /** Raw text is preserved without trimming or normalisation. */
    public static UserInput input(String senderLane, String rawText) {
        if (senderLane == null || senderLane.isBlank()) {
            throw new IllegalArgumentException("senderLane must not be blank");
        }
        if (!LANE_NAME.matcher(senderLane).matches()) {
            throw new IllegalArgumentException("invalid lane name: " + senderLane);
        }
        if (rawText == null || rawText.isBlank()) {
            throw new IllegalArgumentException("rawText must not be blank");
        }
        return UserInput.of(PREFIX + senderLane + SEP + rawText + REPLY_INSTRUCTION + senderLane + REPLY_CLOSE);
    }

    /** Only the start of one TextContent is interpreted as a lane message. */
    public static Optional<Parsed> parsePart(String text) {
        if (text == null || !text.startsWith(PREFIX)) {
            return Optional.empty();
        }
        int nameStart = PREFIX.length();
        int sep = text.indexOf(SEP, nameStart);
        if (sep < 0) {
            return Optional.empty();
        }
        String name = text.substring(nameStart, sep);
        if (!LANE_NAME.matcher(name).matches()) {
            return Optional.empty();
        }
        int payloadStart = sep + SEP.length();
        for (String instruction : new String[] {REPLY_INSTRUCTION, OLD_REPLY_INSTRUCTION, LEGACY_REPLY_INSTRUCTION}) {
            String expectedReply = instruction + name + REPLY_CLOSE;
            int replyPos = text.lastIndexOf(expectedReply);
            if (replyPos >= payloadStart && replyPos + expectedReply.length() == text.length()) {
                return Optional.of(new Parsed(name, text.substring(payloadStart, replyPos)));
            }
        }
        return Optional.empty();
    }

    public record Parsed(String senderLane, String visibleText) {
    }
}
