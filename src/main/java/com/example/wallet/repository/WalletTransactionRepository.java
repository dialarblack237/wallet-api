package com.example.wallet.repository;

import com.example.wallet.domain.TransactionStatus;
import com.example.wallet.domain.TransactionType;
import com.example.wallet.domain.WalletTransaction;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.Optional;

public interface WalletTransactionRepository extends JpaRepository<WalletTransaction, Long> {

    Optional<WalletTransaction> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from WalletTransaction t where t.id = :id")
    Optional<WalletTransaction> findByIdForUpdate(@Param("id") Long id);

    /** Completed transfers sent by an account in [from, to): what the daily limit counts. */
    @Query("""
            select coalesce(sum(t.amount), 0) from WalletTransaction t
            where t.sourceAccount.id = :accountId
              and t.type = :type
              and t.status = :status
              and t.createdAt >= :from
              and t.createdAt < :to
            """)
    long sumSentBetween(@Param("accountId") Long accountId,
                        @Param("type") TransactionType type,
                        @Param("status") TransactionStatus status,
                        @Param("from") Instant from,
                        @Param("to") Instant to);

    /**
     * History of a user: transactions where one of their accounts is the source or the destination.
     * direction is ALL, IN (money arrives in one of their accounts) or OUT (money leaves one).
     * Left joins keep deposits (no source) and withdrawals (no destination).
     */
    @Query("""
            select t from WalletTransaction t
            left join t.sourceAccount s
            left join t.destinationAccount d
            where ((:direction = 'ALL' and (s.owner.id = :userId or d.owner.id = :userId))
                   or (:direction = 'IN' and d.owner.id = :userId)
                   or (:direction = 'OUT' and s.owner.id = :userId))
              and t.type in :types
              and t.status in :statuses
              and t.createdAt >= :from
              and t.createdAt < :to
            """)
    Page<WalletTransaction> search(@Param("userId") Long userId,
                                   @Param("direction") String direction,
                                   @Param("types") Collection<TransactionType> types,
                                   @Param("statuses") Collection<TransactionStatus> statuses,
                                   @Param("from") Instant from,
                                   @Param("to") Instant to,
                                   Pageable pageable);
}
