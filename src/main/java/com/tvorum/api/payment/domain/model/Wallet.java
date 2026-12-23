package com.tvorum.api.payment.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;

import java.math.BigDecimal;

/**
 * Stand-in for the payment context's wallet.
 *
 * <p>The real class belongs to another module of the platform and carries far
 * more (owner, currency, payout state, optimistic locking). It is reduced here
 * to the two balances the ledger reconciles against, so this repository builds
 * and its tests run on their own.
 */
@Entity
@Table(name = "wallets")
@Getter
public class Wallet {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Money the artist can withdraw now. */
    @Column(name = "available_balance", nullable = false, precision = 19, scale = 2)
    private BigDecimal availableBalance = BigDecimal.ZERO;

    /** Money held in escrow until the event has taken place. */
    @Column(name = "pending_balance", nullable = false, precision = 19, scale = 2)
    private BigDecimal pendingBalance = BigDecimal.ZERO;

    public void addToAvailableBalance(BigDecimal amount) {
        availableBalance = availableBalance.add(amount);
    }

    public void subtractFromAvailableBalance(BigDecimal amount) {
        if (availableBalance.compareTo(amount) < 0) {
            throw new IllegalStateException("Insufficient available balance");
        }
        availableBalance = availableBalance.subtract(amount);
    }

    public void addToPendingBalance(BigDecimal amount) {
        pendingBalance = pendingBalance.add(amount);
    }

    public void subtractFromPendingBalance(BigDecimal amount) {
        if (pendingBalance.compareTo(amount) < 0) {
            throw new IllegalStateException("Insufficient pending balance");
        }
        pendingBalance = pendingBalance.subtract(amount);
    }
}
