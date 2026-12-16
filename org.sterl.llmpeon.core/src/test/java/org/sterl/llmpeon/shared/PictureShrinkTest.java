package org.sterl.llmpeon.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

class PictureShrinkTest {
    private final PictureShrink shrink = new PictureShrink(PictureShrink.MAX_PIXELS);

    // UC-RP-10
    @Test
    void transparencyBecomesWhite() throws IOException {
        var source = PictureFixtures.png(new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB));
        var result = ImageIO.read(new ByteArrayInputStream(shrink.toJpeg(source).orElseThrow()));
        assertThat(result.getRGB(10, 10) & 0xffffff).isEqualTo(0xffffff);
    }

    // UC-RP-10
    @Test
    void neverUpscales() throws IOException {
        var result = ImageIO.read(new ByteArrayInputStream(shrink.toJpeg(PictureFixtures.imageBytes(800, 600)).orElseThrow()));
        assertThat(result.getWidth()).isEqualTo(800);
        assertThat(result.getHeight()).isEqualTo(600);
    }

    // UC-RP-10
    @Test
    void portraitUsesLongestEdge() throws IOException {
        var result = ImageIO.read(new ByteArrayInputStream(shrink.toJpeg(PictureFixtures.imageBytes(3000, 6000)).orElseThrow()));
        assertThat(result.getWidth()).isEqualTo(2000);
        assertThat(result.getHeight()).isEqualTo(4000);
    }

    // UC-RP-10
    @Test
    void extremeAspectRatioKeepsAtLeastOnePixel() throws IOException {
        var source = PictureFixtures.png(new BufferedImage(1, 100_000, BufferedImage.TYPE_INT_RGB));
        var result = ImageIO.read(new ByteArrayInputStream(shrink.toJpeg(source).orElseThrow()));
        assertThat(result.getWidth()).isEqualTo(1);
        assertThat(result.getHeight()).isEqualTo(4000);
    }

    // UC-RP-12
    @Test
    void undecodableReturnsEmpty() {
        assertThat(shrink.toJpeg(new byte[] {1, 2, 3})).isEmpty();
    }

    // UC-RP-12
    @Test
    void aboveMaxPixelsIsEmptyWithoutDecoding() throws IOException {
        var source = PictureFixtures.imageBytes(800, 600);
        assertThat(new PictureShrink(100_000).toJpeg(source)).isEmpty();
        assertThat(new PictureShrink(1_000_000).toJpeg(source)).isPresent();
    }

    // UC-RP-12
    @Test
    void defaultLimitUsesLongMath() throws IOException {
        assertThat(PictureShrink.exceedsPixels(50_000, 50_000, PictureShrink.MAX_PIXELS)).isTrue();
        assertThat(PictureShrink.exceedsPixels(10_000, 10_000, PictureShrink.MAX_PIXELS)).isFalse();

    }
}
