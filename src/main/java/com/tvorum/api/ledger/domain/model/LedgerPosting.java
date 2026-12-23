package com.tvorum.api.ledger.domain.model;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * One side of a movement: an amount, and the account it lands in.
 *
 * <p>Signed. Positive means the account gained; negative means it gave. A
 * transaction is a set of these that adds up to nothing, which is the whole
 * point — money is never created or destroyed by an entry, only moved, and an
 * entry that fails to say where from is rejected before it can be stored.
 */
@Entity
@Table(name = "ledger_postings")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LedgerPosting {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transaction_id", nullable = false)
    private LedgerTransaction transaction;

    @Enumerated(EnumType.STRING)
    @Column(name = "account", nullable = false, length = 32)
    private LedgerAccount account;

    /** Which wallet, when the account is a wallet. Null for system accounts. */
    @Column(name = "wallet_id")
    private Long walletId;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    LedgerPosting(LedgerAccount account, Long walletId, BigDecimal amount) {
        if (account == null) {
            throw new IllegalArgumentException("A posting needs an account");
        }
        if (amount == null || amount.signum() == 0) {
            throw new IllegalArgumentException("A posting of nothing is not a posting");
        }
        if (account.requiresWallet() && walletId == null) {
            throw new IllegalArgumentException("A WALLET posting must name the wallet");
        }
        if (!account.requiresWallet() && walletId != null) {
            throw new IllegalArgumentException(account + " is a system account and holds no wallet");
        }
        this.account = account;
        this.walletId = walletId;
        this.amount = amount.setScale(2, java.math.RoundingMode.UNNECESSARY);
    }

    void attachTo(LedgerTransaction transaction) {
        this.transaction = transaction;
    }
}
