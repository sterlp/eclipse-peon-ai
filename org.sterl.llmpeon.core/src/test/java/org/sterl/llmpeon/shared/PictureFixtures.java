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

    public static byte[] imageBytes(int width, int height) throws java.io.IOException {
        var image = new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var random = new java.util.Random(42);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int gray = (x * 128 / width + y * 64 / height + random.nextInt(16));
                image.setRGB(x, y, 0xff000000 | gray * 0x010101);
            }
        }
        return png(image);
    }

    public static byte[] png(java.awt.image.BufferedImage image) throws java.io.IOException {
        var output = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image, "png", output);
        return output.toByteArray();
    }

    public static byte[] noiseBytes(boolean binary) throws java.io.IOException {
        int edge = binary ? 3000 : 2500;
        var image = new java.awt.image.BufferedImage(edge, edge, binary
                ? java.awt.image.BufferedImage.TYPE_BYTE_BINARY : java.awt.image.BufferedImage.TYPE_INT_RGB);
        var random = new java.util.Random(42);
        for (int y = 0; y < edge; y++) {
            for (int x = 0; x < edge; x++) {
                image.setRGB(x, y, binary ? (random.nextBoolean() ? 0xffffff : 0) : random.nextInt(0x1000000));
            }
        }
        var png = png(image);
        return binary ? java.util.Arrays.copyOf(png, Math.max(png.length, 3 * 1024 * 1024 + 1)) : png;
    }

    public static byte[] largeScreenshotBytes() throws java.io.IOException {
        return imageBytes(5000, 3000);
    }

    public static UserMessage of(Picture picture) {
        return new UserMessageBuilder().from(new HarnessInput(picture));
    }
}
