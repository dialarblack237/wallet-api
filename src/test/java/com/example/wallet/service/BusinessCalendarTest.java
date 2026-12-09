package com.example.wallet.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.wallet.config.WalletProperties;
import com.example.wallet.exception.BadRequestException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class BusinessCalendarTest {

    // Africa/Douala is UTC+1 all year.
    private static BusinessCalendar calendarAt(String instant) {
        Clock clock = Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
        WalletProperties props = new WalletProperties("Africa/Douala", "XAF", null, 0, 0, 0);
        return new BusinessCalendar(clock, props);
    }

    @Test
    void nowReturnsClockInstant() {
        assertThat(calendarAt("2026-03-10T12:00:00Z").now()).isEqualTo(Instant.parse("2026-03-10T12:00:00Z"));
    }

    @Test
    void todayUsesBusinessZoneNotUtc() {
        // 23:30 UTC is already 00:30 next day in Douala
        assertThat(calendarAt("2026-03-10T23:30:00Z").today()).isEqualTo(LocalDate.of(2026, 3, 11));
    }

    @Test
    void todayBeforeMidnightLocal() {
        assertThat(calendarAt("2026-03-10T22:59:00Z").today()).isEqualTo(LocalDate.of(2026, 3, 10));
    }

    @Test
    void startOfDayIsLocalMidnight() {
        assertThat(calendarAt("2026-03-10T00:00:00Z").startOfDay(LocalDate.of(2026, 3, 10)))
                .isEqualTo(Instant.parse("2026-03-09T23:00:00Z"));
    }

    @Test
    void endOfDayExclusiveIsNextLocalMidnight() {
        assertThat(calendarAt("2026-03-10T00:00:00Z").endOfDayExclusive(LocalDate.of(2026, 3, 10)))
                .isEqualTo(Instant.parse("2026-03-10T23:00:00Z"));
    }

    @Test
    void fromBoundNullIsEpoch() {
        assertThat(calendarAt("2026-03-10T00:00:00Z").fromBound(null)).isEqualTo(Instant.EPOCH);
    }

    @Test
    void fromBoundWithDate() {
        BusinessCalendar c = calendarAt("2026-03-10T00:00:00Z");
        assertThat(c.fromBound(LocalDate.of(2026, 1, 1))).isEqualTo(c.startOfDay(LocalDate.of(2026, 1, 1)));
    }

    @Test
    void toBoundNullIsFarFuture() {
        assertThat(calendarAt("2026-03-10T00:00:00Z").toBoundExclusive(null))
                .isAfter(Instant.parse("2900-01-01T00:00:00Z"));
    }

    @Test
    void toBoundWithDateIsExclusiveEndOfThatDay() {
        BusinessCalendar c = calendarAt("2026-03-10T00:00:00Z");
        LocalDate d = LocalDate.of(2026, 3, 10);
        assertThat(c.toBoundExclusive(d)).isEqualTo(c.endOfDayExclusive(d));
    }

    @Test
    void requireOrderedAcceptsValidAndNullRanges() {
        BusinessCalendar c = calendarAt("2026-03-10T00:00:00Z");
        LocalDate d = LocalDate.of(2026, 3, 10);
        assertThatCode(() -> {
            c.requireOrdered(d, d);
            c.requireOrdered(d, d.plusDays(1));
            c.requireOrdered(null, d);
            c.requireOrdered(d, null);
            c.requireOrdered(null, null);
        }).doesNotThrowAnyException();
    }

    @Test
    void requireOrderedRejectsReversedRange() {
        BusinessCalendar c = calendarAt("2026-03-10T00:00:00Z");
        assertThatThrownBy(() -> c.requireOrdered(LocalDate.of(2026, 3, 10), LocalDate.of(2026, 3, 9)))
                .isInstanceOf(BadRequestException.class);
    }
}
