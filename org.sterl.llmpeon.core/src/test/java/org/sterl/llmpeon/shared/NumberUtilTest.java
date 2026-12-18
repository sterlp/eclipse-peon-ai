package org.sterl.llmpeon.shared;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.Locale;
import org.junit.jupiter.api.Test;

class NumberUtilTest {
    @Test
    void formatGroupsByLocale() {
        assertThat(NumberUtil.format(120000, Locale.GERMANY)).isEqualTo("120.000");
        assertThat(NumberUtil.format(120000, Locale.US)).isEqualTo("120,000");
    }

    @Test
    void formatShortUnderOneMillionIsWholeThousands() {
        long[] values = {131072, 1000, 999, 0, 999999};
        String[] expected = {"131k", "1k", "0k", "0k", "999k"};
        for (int i = 0; i < values.length; i++) {
            assertThat(NumberUtil.formatShort(values[i], Locale.GERMANY)).isEqualTo(expected[i]);
        }
    }

    @Test
    void formatShortMillionsFollowLocale() {
        long[] values = {1000000, 1234567, 1840000, 33020000, 999999999};
        String[] de = {"1M", "1,23M", "1,84M", "33,02M", "1.000M"};
        String[] us = {"1M", "1.23M", "1.84M", "33.02M", "1,000M"};
        for (int i = 0; i < values.length; i++) {
            assertThat(NumberUtil.formatShort(values[i], Locale.GERMANY)).isEqualTo(de[i]);
            assertThat(NumberUtil.formatShort(values[i], Locale.US)).isEqualTo(us[i]);
        }
    }
}
