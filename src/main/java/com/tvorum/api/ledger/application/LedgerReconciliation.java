package com.tvorum.api.ledger.application;

import com.tvorum.api.ledger.domain.model.LedgerAccount;
import com.tvorum.api.ledger.infrastructure.persistence.LedgerTransactionRepository;
import com.tvorum.api.ledger.infrastructure.acl.WalletBalanceAdapter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Asks the books whether they still agree with the balances.
 *
 * <p>This is the payoff for double entry, and the thing the previous journal
 * could not offer at any price. Three questions, each of which has exactly one
 * acceptable answer:
 *
 * <ol>
 *   <li>Does every transaction sum to zero? The domain refuses to build one
 *       that does not, so this only catches rows written around the
 *       application — a migration, a repair script, a hand-edited row.</li>
 *   <li>Does each wallet's balance match the sum of its postings? This is the
 *       one that would have caught the double escrow release: the second
 *       release moved money and wrote no journal line, so the balance and the
 *       book would have parted company by exactly the released amount.</li>
 *   <li>Does the escrow account match the pending balances it represents? This
 *       is where uncharged commission and unreleased holds surface.</li>
 * </ol>
 *
 * <p>Reports rather than repairs. An automatic correction to a discrepancy in
 * money is a way to destroy the evidence of how it happened; the point of
 * finding it is to look.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LedgerReconciliation {

    private final LedgerTransactionRepository transactions;
    private final WalletBalanceAdapter wallets;

    /** One thing that does not add up. */
    public record Discrepancy(String subject, BigDecimal expected, BigDecimal actual, String detail) {
        public BigDecimal difference() {
            return actual.subtract(expected);
        }
    }

    /**
     * The same question about a single wallet.
     *
     * <p>Useful where the rest of the system's wallets were not created through
     * the ledger — test fixtures, and any wallet whose balance predates the
     * opening-balance migration. Those legitimately disagree, and reporting
     * them is the reconciliation working, not failing.
     */
    @Transactional(readOnly = true)
    public List<Discrepancy> checkWallet(Long walletId) {
        return wallets.byId(walletId)
                .filter(w -> transactions.walletBalance(walletId).compareTo(w.available()) != 0)
                .map(w -> List.of(new Discrepancy("wallet:" + walletId,
                        transactions.walletBalance(walletId), w.available(),
                        "available balance disagrees with the sum of its postings")))
                .orElseGet(List::of);
    }

    /** @return everything that disagrees; empty means the books are sound */
    @Transactional(readOnly = true)
    public List<Discrepancy> check() {
        List<Discrepancy> found = new ArrayList<>();

        for (Long id : transactions.findUnbalancedTransactionIds()) {
            found.add(new Discrepancy("transaction:" + id, BigDecimal.ZERO, BigDecimal.ZERO,
                    "postings do not sum to zero — written around the application"));
        }

        BigDecimal totalPending = BigDecimal.ZERO;
        List<WalletBalanceAdapter.WalletBalances> allWallets = wallets.all();
        for (var wallet : allWallets) {
            BigDecimal booked = transactions.walletBalance(wallet.walletId());
            if (booked.compareTo(wallet.available()) != 0) {
                found.add(new Discrepancy("wallet:" + wallet.walletId(), booked, wallet.available(),
                        "available balance disagrees with the sum of its postings"));
            }
            totalPending = totalPending.add(wallet.pending());
        }

        BigDecimal bookedEscrow = transactions.systemAccountBalance(LedgerAccount.ESCROW);
        if (bookedEscrow.compareTo(totalPending) != 0) {
            found.add(new Discrepancy("account:ESCROW", bookedEscrow, totalPending,
                    "escrow account disagrees with the sum of pending balances"));
        }

        if (found.isEmpty()) {
            log.info("[LedgerReconciliation] Books balance: {} wallets checked, escrow {}",
                    allWallets.size(), bookedEscrow);
        } else {
            found.forEach(d -> log.error(
                    "[LedgerReconciliation] {} — books say {}, balances say {} (difference {}): {}",
                    d.subject(), d.expected(), d.actual(), d.difference(), d.detail()));
        }
        return found;
    }
}
