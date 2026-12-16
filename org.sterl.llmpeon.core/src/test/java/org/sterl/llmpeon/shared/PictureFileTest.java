package org.sterl.llmpeon.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.sterl.llmpeon.AbstractMemoryFileTest;

import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;

class PictureFileTest extends AbstractMemoryFileTest {

    private static final int MB4 = 4 * 1024 * 1024;

    // UC-RP-10
    @Test
    void largeScreenshotIsShrunkToJpeg() throws IOException {
        var file = Files.write(tmp.resolve("large.png"), PictureFixtures.largeScreenshotBytes());
        var original = Files.readAllBytes(file);
        assertThat(original.length).isBetween(3 * 1024 * 1024 + 1, 20 * 1024 * 1024);
        var picture = PictureFile.load(file, "large.png");
        var sent = Base64.getDecoder().decode(picture.base64());
        assertThat(picture.mime()).isEqualTo("image/jpeg");
        assertThat(sent).startsWith((byte) 0xff, (byte) 0xd8, (byte) 0xff).hasSizeLessThanOrEqualTo(MB4);
        var image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(sent));
        assertThat(image.getWidth()).isEqualTo(4000);
        assertThat(image.getHeight()).isEqualTo(2400);
        assertThat(picture.originalSizeBytes()).isEqualTo(original.length);
        assertThat(picture.sizeBytes()).isEqualTo(sent.length);
        assertThat(picture.resultText()).isEqualTo("📷 large.png (" + FileUtils.sizeLabel(original.length)
                + " → " + FileUtils.sizeLabel(sent.length) + ", JPEG 85 %) — picture follows in the next user message");
        assertThat(Files.readAllBytes(file)).isEqualTo(original);
    }

    // UC-RP-11
    @Test
    void smallPictureStaysByteIdentical() throws IOException {
        var original = java.util.Arrays.copyOf(PictureFixtures.imageBytes(800, 600), 2 * 1024 * 1024);
        var file = Files.write(tmp.resolve("small.png"), original);
        var picture = PictureFile.load(file);
        assertThat(picture.mime()).isEqualTo("image/png");
        assertThat(Base64.getDecoder().decode(picture.base64())).isEqualTo(Files.readAllBytes(file));
        assertThat(picture.resultText()).doesNotContain("→");
    }

    // UC-RP-11
    @Test
    void exactlyThreeMbStaysUnchangedAndOneByteMoreIsDecoded() throws IOException {
        var png = PictureFixtures.imageBytes(20, 20);
        for (int size : new int[] {3 * 1024 * 1024, 3 * 1024 * 1024 + 1}) {
            var bytes = java.util.Arrays.copyOf(png, size);
            var picture = PictureFile.load(Files.write(tmp.resolve("boundary.png"), bytes));
            assertThat(picture.mime()).isEqualTo(size == 3 * 1024 * 1024 ? "image/png" : "image/jpeg");
            if (size == 3 * 1024 * 1024) assertThat(Base64.getDecoder().decode(picture.base64())).isEqualTo(bytes);
        }
    }

    // UC-RP-12
    @Test
    void undecodableLargePictureIsRejectedWithOriginalSize() throws IOException {
        var bytes = new byte[5 * 1024 * 1024];
        System.arraycopy(new byte[] {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'}, 0, bytes, 0, 12);
        var file = Files.write(tmp.resolve("big.webp"), bytes);
        assertThatThrownBy(() -> PictureFile.load(file, "big.webp"))
                .hasMessage("picture too large: 5.0 MB, max 4 MB — big.webp");
    }

    // UC-RP-12
    @Test
    void undecodableBetween3And4MbGoesOutUnchanged() throws IOException {
        var bytes = PictureFixtures.pngBytes(7 * 1024 * 1024 / 2);
        var picture = PictureFile.load(Files.write(tmp.resolve("broken.png"), bytes));
        assertThat(picture.mime()).isEqualTo("image/png");
        assertThat(Base64.getDecoder().decode(picture.base64())).isEqualTo(bytes);
    }

    // UC-RP-12
    @Test
    void aboveDecodeCapIsRejectedWithoutDecoding() throws IOException {
        var file = Files.write(tmp.resolve("huge.png"), new byte[21 * 1024 * 1024]);
        assertThatThrownBy(() -> PictureFile.load(file, "huge.png"))
                .hasMessage("picture too large: 21.0 MB, max 4 MB — huge.png");
    }

    // UC-RP-12
    @Test
    void oversizedJpegIsRejectedWithOriginalSize() throws IOException {
        var original = PictureFixtures.noiseBytes(false);
        assertThat(original.length).isBetween(MB4 + 1, 20 * 1024 * 1024);
        assertThat(new PictureShrink(PictureShrink.MAX_PIXELS).toJpeg(original).orElseThrow().length).isGreaterThan(MB4);
        var file = Files.write(tmp.resolve("noise.png"), original);
        assertThatThrownBy(() -> PictureFile.load(file, "noise.png"))
                .hasMessage(String.format(java.util.Locale.ROOT,
                        "picture too large: %.1f MB, max 4 MB — noise.png", original.length / (1024.0 * 1024.0)));
    }

    // UC-RP-12
    @Test
    void oversizedJpegKeepsSmallOriginalUnchanged() throws IOException {
        var original = PictureFixtures.noiseBytes(true);
        assertThat(original.length).isBetween(3 * 1024 * 1024 + 1, MB4);
        assertThat(new PictureShrink(PictureShrink.MAX_PIXELS).toJpeg(original).orElseThrow().length).isGreaterThan(MB4);
        var file = Files.write(tmp.resolve("binary.png"), original);
        var picture = PictureFile.load(file, "binary.png");
        assertThat(picture.mime()).isEqualTo("image/png");
        assertThat(Base64.getDecoder().decode(picture.base64())).isEqualTo(original);
        assertThat(picture.resultText()).isEqualTo("📷 binary.png (" + FileUtils.sizeLabel(original.length)
                + ") — picture follows in the next user message");
    }

    // UC-RP-10
    @Test
    void signatureIsCheckedBeforeShrinking() throws IOException {
        var bytes = PictureFixtures.imageBytes(3000, 2000);
        assertThat(bytes.length).isBetween(3 * 1024 * 1024 + 1, 20 * 1024 * 1024);
        var file = Files.write(tmp.resolve("fake.jpg"), bytes);
        assertThatThrownBy(() -> PictureFile.load(file, "fake.jpg"))
                .hasMessage("not a valid jpg picture — fake.jpg");
    }

    // UC-RP-3
    @Test
    void exactly4MbIsLoadedAndOnePastItIsRejectedWithTheRealSize() throws IOException {
        // GIVEN
        var ok = Files.write(tmp.resolve("exact.PNG"), PictureFixtures.pngBytes(MB4));
        var big = Files.write(tmp.resolve("big.png"), PictureFixtures.pngBytes(MB4 + 1));

        // WHEN + THEN — the cap is "> 4 MB", the extension is case-insensitive
        var loaded = PictureFile.load(ok);
        assertThat(loaded.mime()).isEqualTo("image/png");
        assertThat(loaded.sizeBytes()).isEqualTo(MB4);
        assertThat(Base64.getDecoder().decode(loaded.base64())).hasSize(MB4);
        assertThatThrownBy(() -> PictureFile.load(big))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("picture too large: 4.0 MB, max 4 MB — ");
    }

    // UC-RP-3
    @Test
    void sevenMbNamesTheRealSize() throws IOException {
        var seven = Files.write(tmp.resolve("seven.png"), PictureFixtures.pngBytes(7 * 1024 * 1024));

        assertThatThrownBy(() -> PictureFile.load(seven))
                .hasMessageStartingWith("picture too large: 7.0 MB, max 4 MB — ");
    }

    // UC-RP-3
    @Test
    void unsupportedTypeAndMissingFileAreIllegalArguments() throws IOException {
        var txt = Files.writeString(tmp.resolve("notes.txt"), "hello");

        assertThatThrownBy(() -> PictureFile.load(txt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("unsupported picture type: .txt (png, jpg, jpeg, gif, webp) — ");
        assertThatThrownBy(() -> PictureFile.load(tmp.resolve("missing.png")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("File not found")
                .hasMessageContaining("missing.png");
    }

    // UC-RP-8
    @Test
    void theDisplayPathIsTheOnlyPathInResultHeadPlaceholderAndErrors() throws IOException {
        // GIVEN — a real file under a clearly different disk path
        var dir = Files.createDirectories(tmp.resolve("unique-7f3a/real"));
        var disk = Files.write(dir.resolve("real-disk-location.png"), PictureFixtures.pngBytes(16));
        var diskPath = disk.toAbsolutePath().normalize().toString();

        // WHEN
        var picture = PictureFile.load(disk, "/proj/a.png");
        var message = PictureFixtures.of(picture);

        // THEN
        assertThat(picture.resultText()).contains("/proj/a.png").doesNotContain(diskPath);
        var nl = System.lineSeparator();
        assertThat(message.contents().getFirst()).isEqualTo(TextContent.from(
                "//-- Start picture: /proj/a.png" + nl + "added by the picture tool, not typed by the user" + nl
                + "//-- End picture: /proj/a.png"));
        var placeholder = ChatMessageUtil.toString((UserMessage) message);
        assertThat(placeholder).contains("[picture removed for compact: /proj/a.png]").doesNotContain("unique-7f3a");
    }

    // UC-RP-8
    @Test
    void tooLargeNamesTheDisplayPathNotTheDiskPath() throws IOException {
        var dir = Files.createDirectories(tmp.resolve("unique-9c1d/real"));
        var big = Files.write(dir.resolve("real-disk-location.png"), PictureFixtures.pngBytes(MB4 + 1));

        assertThatThrownBy(() -> PictureFile.load(big, "/proj/big.png"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("picture too large: ")
                .hasMessageContaining("/proj/big.png")
                .message().doesNotContain("unique-9c1d");
    }

    // UC-RP-8
    @Test
    void missingFileNamesTheDisplayPathNotTheDiskPath() {
        Path disk = tmp.resolve("unique-2b8e/real-disk-location.png");

        assertThatThrownBy(() -> PictureFile.load(disk, "/proj/missing.png"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("File not found")
                .hasMessageContaining("/proj/missing.png")
                .message().doesNotContain("unique-2b8e");
    }
}
