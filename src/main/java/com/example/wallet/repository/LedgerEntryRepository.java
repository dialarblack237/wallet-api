package com.example.wallet.repository;

import com.example.wallet.domain.EntryDirection;
import com.example.wallet.domain.LedgerEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    /** Entries of an account in [from, to), oldest first (the sort comes from the Pageable). */
    Page<LedgerEntry> findByAccountIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
            Long accountId, Instant from, Instant to, Pageable pageable);

    /** The latest entry before an instant: its balanceAfter is the balance at that instant. */
    Optional<LedgerEntry> findFirstByAccountIdAndCreatedAtLessThanOrderByIdDesc(Long accountId, Instant before);

    @Query("""
            select coalesce(sum(e.amount), 0) from LedgerEntry e
            where e.account.id = :accountId
              and e.direction = :direction
              and e.createdAt >= :from
              and e.createdAt < :to
            """)
    long sumBetween(@Param("accountId") Long accountId,
                    @Param("direction") EntryDirection direction,
                    @Param("from") Instant from,
                    @Param("to") Instant to);

    /** Per account: sum(CREDIT) - sum(DEBIT). Row = [accountId, net]. */
    @Query("""
            select e.account.id,
                   coalesce(sum(case when e.direction = com.example.wallet.domain.EntryDirection.CREDIT
                                     then e.amount else -e.amount end), 0)
            from LedgerEntry e
            group by e.account.id
            """)
    List<Object[]> netByAccount();

    List<LedgerEntry> findByTransactionIdOrderByIdAsc(Long transactionId);
}
