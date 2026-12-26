package org.sterl.llmpeon.lane;

import java.util.Locale;
import java.util.Objects;

import org.sterl.llmpeon.agent.model.UserInput;

/**
 * The one public entry point for lane-message operations — sending and listing.
 * Knows the {@link LaneDirectory} port but nothing concrete: no registry, no
 * runtime, no core, no file access.
 *
 * <p>Send validates the target lane name and delegates named admission to the
 * directory; the result is {@code "ok"} on successful admission, not on model
 * response. The directory resolves the name, checks own-lane and readiness,
 * and forwards the input.</p>
 */
public final class LaneMessages {

    private final LaneDirectory directory;

    public LaneMessages(LaneDirectory directory) {
        this.directory = Objects.requireNonNull(directory, "directory");
    }

    /**
     * Sends a text message from one lane to another. The sender lane is embedded
     * in the codec format; the delivery only needs the target.
     *
     * @param senderId   the stable project id of the sender
     * @param senderLane the registered project name of the sender (for the codec)
     * @param lane       the target lane name (registered project name)
     * @param text       the raw message text
     * @return {@code "ok"} when the target admitted the input
     * @throws IllegalArgumentException target unknown, own lane, not ready, retired,
     *         or invalid parameters
     */
    public String send(String senderId, String senderLane, String lane, String text) {
        if (senderId == null || senderId.isBlank()) {
            throw new IllegalArgumentException("senderId must not be blank");
        }
        if (senderLane == null || senderLane.isBlank()) {
            throw new IllegalArgumentException("senderLane must not be blank");
        }
        if (lane == null || lane.isBlank()) {
            throw new IllegalArgumentException("lane must not be blank");
        }
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("text must not be blank");
        }
        UserInput input = LaneMessageCodec.input(senderLane, text);
        directory.admit(senderId, lane, input);
        return "ok";
    }

    /**
     * Lists all registered lanes, one per line, in R-FM-2 format:
     * {@code <project name> - <docIndex> -- status: busy|idle|fetching|error}
     * (R-FM-2). Empty directory returns {@code ""}.
     */
    public String list() {
        var lanes = directory.lanes();
        if (lanes.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (LaneDirectory.Lane lane : lanes) {
            sb.append(lane.name()).append(" - ").append(lane.docIndex())
                    .append(" -- status: ")
                    .append(lane.status().name().toLowerCase(Locale.ROOT))
                    .append('\n');
        }
        return sb.toString();
    }
}
