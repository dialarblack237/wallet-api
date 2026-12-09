package com.example.wallet.util;

import com.example.wallet.exception.BadRequestException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.Set;
import java.util.TreeSet;

/** Builds a safe Pageable from query parameters: bounded size and a whitelist of sortable fields. */
public final class PageRequests {

    public static final int MAX_SIZE = 100;

    private PageRequests() {}

    public static Pageable of(int page, int size, String sort, Set<String> allowed, Sort defaultSort) {
        if (page < 0) {
            throw new BadRequestException("page must be 0 or greater");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new BadRequestException("size must be between 1 and " + MAX_SIZE);
        }
        Sort order = defaultSort;
        if (sort != null && !sort.isBlank()) {
            String[] parts = sort.split(",");
            String field = parts[0].trim();
            if (!allowed.contains(field)) {
                throw new BadRequestException("cannot sort by '" + field + "'. Allowed: "
                        + String.join(", ", new TreeSet<>(allowed)));
            }
            Sort.Direction direction = Sort.Direction.ASC;
            if (parts.length > 1) {
                String d = parts[1].trim();
                if (d.equalsIgnoreCase("desc")) {
                    direction = Sort.Direction.DESC;
                } else if (!d.equalsIgnoreCase("asc")) {
                    throw new BadRequestException("sort direction must be asc or desc");
                }
            }
            order = Sort.by(direction, field);
        }
        // id as a tie-breaker keeps page boundaries stable
        return PageRequest.of(page, size, order.and(Sort.by("id")));
    }
}
