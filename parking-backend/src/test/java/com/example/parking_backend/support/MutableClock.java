package com.example.parking_backend.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** Sat koji testovi mogu da pomeraju (cena po dobu dana, istek sesije, upit statusa). */
public class MutableClock extends Clock {

    /** sreda, 11:00 po beogradskom vremenu: naplata važi u svim zonama */
    public static final Instant DEFAULT_NOW = Instant.parse("2026-12-02T10:00:00Z");

    private volatile Instant now = DEFAULT_NOW;

    public void set(Instant instant) {
        this.now = instant;
    }

    public void advance(Duration duration) {
        this.now = now.plus(duration);
    }

    public void reset() {
        this.now = DEFAULT_NOW;
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Instant instant() {
        return now;
    }
}
