package org.sterl.llmpeon.shared;

import java.util.Locale;
import java.util.OptionalInt;

/**
 * Single format for assignment results and chat lines (docs/token-usage.md R6).
 * Receives assignment-local counters and the request's effective locale.
 */
public final class StatsLine {
    private StatsLine() {}

    public static String of(String agent, boolean failed, CallStats stats, long contextTokens,
            boolean contextIsEstimate, OptionalInt contextPercent, TokenStats tokens, int compacts, Locale locale) {
        return agent + (failed ? " failed " : " done ") + stats.clockTime() + " · " + stats.duration()
                + " · context " + (contextIsEstimate ? "~" : "") + NumberUtil.formatShort(contextTokens, locale)
                + (contextPercent.isPresent() ? " (" + contextPercent.getAsInt() + "%)" : "")
                + " · ↑ " + NumberUtil.formatShort(tokens.getSent(), locale)
                + (tokens.getCachedRead() > 0 ? " (cached " + NumberUtil.formatShort(tokens.getCachedRead(), locale) + ")" : "")
                + " · ↓ " + NumberUtil.formatShort(tokens.getReceived(), locale)
                + (compacts > 0 ? " · " + compacts + " compacts" : "");
    }

    public static OptionalInt percentOf(long used, long budget) {
        return budget <= 0 ? OptionalInt.empty() : OptionalInt.of(Math.round(100f * used / budget));
    }
}
