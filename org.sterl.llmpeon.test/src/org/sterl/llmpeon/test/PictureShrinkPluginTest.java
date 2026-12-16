package org.sterl.llmpeon.test;

import static org.junit.Assert.assertArrayEquals;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;

import javax.imageio.ImageIO;

import org.junit.Test;
import org.sterl.llmpeon.shared.PictureShrink;

public class PictureShrinkPluginTest {
    // UC-RP-10
    @Test
    public void jpegEncodingWorksInsideOsgi() throws Exception {
        var source = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB), "png", source);
        var jpeg = new PictureShrink(PictureShrink.MAX_PIXELS).toJpeg(source.toByteArray()).orElseThrow();
        assertArrayEquals(new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff}, Arrays.copyOf(jpeg, 3));
    }
}
