package org.sterl.llmpeon.shared;

import org.sterl.llmpeon.agent.UserMessageBuilder;
import org.sterl.llmpeon.agent.model.HarnessInput;

import dev.langchain4j.data.message.UserMessage;

/** Test fixture: builds the picture tool's user message. */
public final class PictureFixtures {

    private PictureFixtures() {}

    public static byte[] pngBytes(int size) {
        var bytes = new byte[size];
        var signature = new byte[] { (byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a };
        System.arraycopy(signature, 0, bytes, 0, signature.length);
        return bytes;
    }

    public static UserMessage of(Picture picture) {
        return new UserMessageBuilder().from(new HarnessInput(picture));
    }
}
