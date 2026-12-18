package org.sterl.llmpeon.shared;

import java.text.NumberFormat;
import java.util.Locale;

public final class NumberUtil {
    private NumberUtil() {}

    public static String format(long number) {
        return format(number, Locale.getDefault());
    }

    public static String format(long number, Locale locale) {
        return NumberFormat.getIntegerInstance(locale).format(number);
    }

    public static String formatShort(long number) {
        return formatShort(number, Locale.getDefault());
    }

    public static String formatShort(long number, Locale locale) {
        if (number < 1_000_000) return (number / 1000) + "k";
        var format = NumberFormat.getInstance(locale);
        format.setMaximumFractionDigits(2);
        return format.format(number / 1_000_000.0) + "M";
    }
}
