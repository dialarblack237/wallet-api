package com.example.wallet.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Business limits, bound from app.wallet.*. Every amount is in INTEGER MINOR UNITS of the
 * account currency (XAF has no decimals, so 1 unit = 1 franc). Defaults are repeated here so a
 * missing value never produces a zero limit.
 *
 * @param zone               time zone that defines "a day" for the daily transfer limit
 * @param defaultCurrency    currency used when an account is created without one
 * @param currencies         currencies that can be opened
 * @param minAmount          smallest amount of one operation
 * @param maxAmount          largest amount of one operation
 * @param dailyTransferLimit most a source account may send in one day (completed transfers)
 */
@ConfigurationProperties(prefix = "app.wallet")
public record WalletProperties(
        String zone,
        String defaultCurrency,
        List<String> currencies,
        long minAmount,
        long maxAmount,
        long dailyTransferLimit
) {
    public WalletProperties {
        if (zone == null || zone.isBlank()) {
            zone = "Africa/Douala";
        }
        ZoneId.of(zone); // fail fast on a bad zone name
        if (defaultCurrency == null || defaultCurrency.isBlank()) {
            defaultCurrency = "XAF";
        }
        defaultCurrency = defaultCurrency.trim().toUpperCase(Locale.ROOT);
        List<String> normalized = new ArrayList<>();
        if (currencies != null) {
            for (String c : currencies) {
                if (c != null && !c.isBlank()) {
                    normalized.add(c.trim().toUpperCase(Locale.ROOT));
                }
            }
        }
        if (normalized.isEmpty()) {
            normalized.add("XAF");
        }
        if (!normalized.contains(defaultCurrency)) {
            normalized.add(defaultCurrency);
        }
        currencies = List.copyOf(normalized);
        if (minAmount <= 0) {
            minAmount = 100;
        }
        if (maxAmount <= 0) {
            maxAmount = 2_000_000;
        }
        if (dailyTransferLimit <= 0) {
            dailyTransferLimit = 5_000_000;
        }
        if (maxAmount < minAmount) {
            throw new IllegalArgumentException("app.wallet.max-amount must be >= min-amount");
        }
    }

    public ZoneId zoneId() {
        return ZoneId.of(zone);
    }
}
