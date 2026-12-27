package org.sterl.llmpeon;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

public class MutableClock extends Clock {
    private static final Instant T0 = Instant.parse("2026-09-22T14:32:00Z");
    private Instant instant = T0;

    public void advance(Duration d) { instant = instant.plus(d); }
    @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
    @Override public Clock withZone(ZoneId zone) { return this; }
    @Override public Instant instant() { return instant; }
}
