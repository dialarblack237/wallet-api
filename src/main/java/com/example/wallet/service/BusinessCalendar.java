package com.example.wallet.service;

import com.example.wallet.config.WalletProperties;
import com.example.wallet.exception.BadRequestException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/** Turns calendar dates into instants in the business time zone ("a day" means a local day). */
@Component
public class BusinessCalendar {

    private static final Instant FAR_FUTURE = Instant.parse("2999-12-31T00:00:00Z");

    private final Clock clock;
    private final ZoneId zone;

    public BusinessCalendar(Clock clock, WalletProperties props) {
        this.clock = clock;
        this.zone = props.zoneId();
    }

    public Instant now() {
        return clock.instant();
    }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(zone));
    }

    public Instant startOfDay(LocalDate date) {
        return date.atStartOfDay(zone).toInstant();
    }

    /** First instant after the given day. */
    public Instant endOfDayExclusive(LocalDate date) {
        return date.plusDays(1).atStartOfDay(zone).toInstant();
    }

    /** Lower bound for an optional "from" date (inclusive). */
    public Instant fromBound(LocalDate from) {
        return from == null ? Instant.EPOCH : startOfDay(from);
    }

    /** Upper bound (exclusive) for an optional "to" date that is inclusive. */
    public Instant toBoundExclusive(LocalDate to) {
        return to == null ? FAR_FUTURE : endOfDayExclusive(to);
    }

    public void requireOrdered(LocalDate from, LocalDate to) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new BadRequestException("'to' must not be before 'from'");
        }
    }
}
