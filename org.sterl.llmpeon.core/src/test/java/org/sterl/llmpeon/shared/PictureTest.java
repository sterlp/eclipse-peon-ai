package org.sterl.llmpeon.shared;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PictureTest {

    @ParameterizedTest
    @CsvSource({"36966, 36.1 KB", "2048, 2 KB"})
    void kbUsesTheSharedSizeLabel(long bytes, String expected) {
        assertThat(new Picture("picture.png", "image/png", "", bytes, bytes).kb()).isEqualTo(expected);
    }
}
