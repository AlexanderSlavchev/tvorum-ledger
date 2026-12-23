package com.tvorum.api.ledger.infrastructure.persistence;

import com.tvorum.api.ledger.domain.model.LedgerAccount;
import com.tvorum.api.ledger.domain.model.LedgerTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Repository
public interface LedgerTransactionRepository extends JpaRepository<LedgerTransaction, Long> {

    Optional<LedgerTransaction> findByIdempotencyKey(String idempotencyKey);

    org.springframework.data.domain.Page<LedgerTransaction> findByBookingId(
            Long bookingId, org.springframework.data.domain.Pageable pageable);

    /** Every movement that touched this wallet, from either side. */
    @Query("SELECT DISTINCT t FROM LedgerTransaction t JOIN t.postings p WHERE p.walletId = :walletId")
    org.springframework.data.domain.Page<LedgerTransaction> findTouchingWallet(
            @Param("walletId") Long walletId, org.springframework.data.domain.Pageable pageable);

    /**
     * Transactions whose postings do not sum to zero.
     *
     * <p>Should always be empty: the domain refuses to build an unbalanced
     * transaction. Asked anyway, because an invariant nobody checks is a
     * comment — and this one would also catch a row written around the
     * application, by a migration or a repair script.
     */
    @Query("SELECT p.transaction.id FROM LedgerPosting p "
            + "GROUP BY p.transaction.id HAVING SUM(p.amount) <> 0")
    List<Long> findUnbalancedTransactionIds();

    /** What the books say a wallet's available balance is. */
    @Query("SELECT COALESCE(SUM(p.amount), 0) FROM LedgerPosting p "
            + "WHERE p.account = com.tvorum.api.ledger.domain.model.LedgerAccount.WALLET "
            + "AND p.walletId = :walletId")
    BigDecimal walletBalance(@Param("walletId") Long walletId);

    /** What one booking put into a system account — revenue, escrow, external. */
    @Query("SELECT COALESCE(SUM(p.amount), 0) FROM LedgerPosting p "
            + "WHERE p.account = :account AND p.transaction.bookingId = :bookingId")
    BigDecimal systemAccountBalanceForBooking(@Param("account") LedgerAccount account,
                                              @Param("bookingId") Long bookingId);

    /** What the books say is held in escrow across the platform. */
    @Query("SELECT COALESCE(SUM(p.amount), 0) FROM LedgerPosting p WHERE p.account = :account")
    BigDecimal systemAccountBalance(@Param("account") LedgerAccount account);
}
