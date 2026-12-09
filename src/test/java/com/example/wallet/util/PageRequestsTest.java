package com.example.wallet.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.wallet.exception.BadRequestException;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

class PageRequestsTest {

    private static final Set<String> ALLOWED = Set.of("createdAt", "amount");
    private static final Sort DEFAULT = Sort.by(Sort.Direction.DESC, "createdAt");

    @Test
    void usesDefaultSortWhenNoneGiven() {
        Pageable p = PageRequests.of(0, 20, null, ALLOWED, DEFAULT);
        assertThat(p.getPageNumber()).isZero();
        assertThat(p.getPageSize()).isEqualTo(20);
        assertThat(p.getSort().getOrderFor("createdAt").getDirection()).isEqualTo(Sort.Direction.DESC);
        assertThat(p.getSort().getOrderFor("id")).isNotNull();
    }

    @Test
    void blankSortFallsBackToDefault() {
        Pageable p = PageRequests.of(1, 10, "  ", ALLOWED, DEFAULT);
        assertThat(p.getSort().getOrderFor("createdAt")).isNotNull();
    }

    @Test
    void sortFieldDefaultsToAscending() {
        Pageable p = PageRequests.of(0, 10, "amount", ALLOWED, DEFAULT);
        assertThat(p.getSort().getOrderFor("amount").getDirection()).isEqualTo(Sort.Direction.ASC);
        assertThat(p.getSort().getOrderFor("createdAt")).isNull();
    }

    @Test
    void sortDirectionDescIsCaseInsensitive() {
        Pageable p = PageRequests.of(0, 10, "amount,DESC", ALLOWED, DEFAULT);
        assertThat(p.getSort().getOrderFor("amount").getDirection()).isEqualTo(Sort.Direction.DESC);
    }

    @Test
    void idIsAlwaysTieBreaker() {
        Pageable p = PageRequests.of(0, 10, "amount,asc", ALLOWED, DEFAULT);
        assertThat(p.getSort().getOrderFor("id")).isNotNull();
    }

    @Test
    void rejectsNegativePage() {
        assertThatThrownBy(() -> PageRequests.of(-1, 10, null, ALLOWED, DEFAULT))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("page");
    }

    @Test
    void rejectsSizeZero() {
        assertThatThrownBy(() -> PageRequests.of(0, 0, null, ALLOWED, DEFAULT))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void rejectsSizeAboveMax() {
        assertThatThrownBy(() -> PageRequests.of(0, PageRequests.MAX_SIZE + 1, null, ALLOWED, DEFAULT))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void acceptsMaxSize() {
        assertThat(PageRequests.of(0, PageRequests.MAX_SIZE, null, ALLOWED, DEFAULT).getPageSize())
                .isEqualTo(100);
    }

    @Test
    void rejectsUnknownSortField() {
        assertThatThrownBy(() -> PageRequests.of(0, 10, "password", ALLOWED, DEFAULT))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("password")
                .hasMessageContaining("amount, createdAt");
    }

    @Test
    void rejectsUnknownDirection() {
        assertThatThrownBy(() -> PageRequests.of(0, 10, "amount,sideways", ALLOWED, DEFAULT))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("asc or desc");
    }
}
