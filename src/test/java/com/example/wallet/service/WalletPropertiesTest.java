package com.example.wallet.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.wallet.config.WalletProperties;
import java.util.List;
import org.junit.jupiter.api.Test;

class WalletPropertiesTest {

    @Test
    void defaultsAreAppliedForMissingValues() {
        WalletProperties p = new WalletProperties(null, null, null, 0, 0, 0);
        assertThat(p.zone()).isEqualTo("Africa/Douala");
        assertThat(p.defaultCurrency()).isEqualTo("XAF");
        assertThat(p.currencies()).containsExactly("XAF");
        assertThat(p.minAmount()).isEqualTo(100);
        assertThat(p.maxAmount()).isEqualTo(2_000_000);
        assertThat(p.dailyTransferLimit()).isEqualTo(5_000_000);
    }

    @Test
    void currenciesAreNormalizedAndDefaultIsIncluded() {
        WalletProperties p = new WalletProperties("UTC", " eur ", List.of("usd", " ", "usd"), 1, 10, 100);
        assertThat(p.defaultCurrency()).isEqualTo("EUR");
        assertThat(p.currencies()).contains("USD", "EUR");
    }

    @Test
    void maxBelowMinIsRejected() {
        assertThatThrownBy(() -> new WalletProperties("UTC", "XAF", null, 500, 100, 1000))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void badZoneFailsFast() {
        assertThatThrownBy(() -> new WalletProperties("Mars/Olympus", "XAF", null, 1, 10, 100))
                .isInstanceOf(RuntimeException.class);
    }
}
