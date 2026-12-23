package com.tvorum.api.ledger.application;

import com.tvorum.api.ledger.domain.model.LedgerAccount;
import com.tvorum.api.ledger.domain.model.LedgerEntryType;
import com.tvorum.api.ledger.domain.model.LedgerTransaction;
import com.tvorum.api.ledger.infrastructure.persistence.LedgerTransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static com.tvorum.api.ledger.domain.model.LedgerTransaction.system;
import static com.tvorum.api.ledger.domain.model.LedgerTransaction.wallet;

/**
 * Every movement of money, recorded from both sides.
 *
 * <p>One method per thing that can actually happen, rather than a generic
 * "post these amounts": the accounts a movement touches are a property of the
 * movement, not a decision for the caller. A caller that could choose would
 * eventually choose wrong, and a wrong pair of accounts still balances.
 *
 * <p>Repeat calls are absorbed. Each movement carries an idempotency key that
 * is unique in the database, so a retried webhook or a scheduler firing twice
 * collides on insert and is logged rather than posted again — the same
 * arithmetic that was previously left to each caller remembering to check.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DoubleEntryLedger {

    private final LedgerTransactionRepository transactions;

    /**
     * A client's payment arrives: the deposit is the artist's immediately, the
     * balance is held.
     *
     * <p>{@code EXTERNAL} gives what the card network brought in, so the two
     * destinations and the source cancel out.
     */
    @Transactional
    public void escrowPaymentReceived(Long walletId, Long bookingId,
                                      BigDecimal deposit, BigDecimal balance) {
        BigDecimal total = deposit.add(balance);
        record(LedgerTransaction.of(LedgerEntryType.DEPOSIT_RECEIVED, bookingId,
                "escrow-payment:" + bookingId,
                "Client payment for booking #" + bookingId,
                system(LedgerAccount.EXTERNAL, total.negate()),
                wallet(walletId, deposit),
                system(LedgerAccount.ESCROW, balance)));
    }

    /** The held balance becomes the artist's to withdraw. */
    @Transactional
    public void escrowReleased(Long walletId, Long bookingId, BigDecimal amount) {
        record(LedgerTransaction.of(LedgerEntryType.RELEASE_HOLD, bookingId,
                "escrow-release:" + bookingId,
                "Escrow released for booking #" + bookingId,
                system(LedgerAccount.ESCROW, amount.negate()),
                wallet(walletId, amount)));
    }

    /** The platform's cut, moved out of the artist's balance and into revenue. */
    @Transactional
    public void platformFeeCharged(Long walletId, Long bookingId, BigDecimal amount) {
        record(LedgerTransaction.of(LedgerEntryType.PLATFORM_FEE, bookingId,
                "platform-fee:" + bookingId,
                "Platform commission for booking #" + bookingId,
                wallet(walletId, amount.negate()),
                system(LedgerAccount.PLATFORM_REVENUE, amount)));
    }

    /** An artist withdraws to their bank: the money leaves the platform. */
    @Transactional
    public void payoutExecuted(Long walletId, String payoutPublicId, BigDecimal amount) {
        record(LedgerTransaction.of(LedgerEntryType.PAYOUT, null,
                "payout:" + payoutPublicId,
                "Payout " + payoutPublicId,
                wallet(walletId, amount.negate()),
                system(LedgerAccount.EXTERNAL, amount)));
    }

    /**
     * A refund to the client.
     *
     * @param fromEscrow true while the money is still held; false once it has
     *                   been released, in which case it comes back out of the
     *                   artist's balance. Getting this wrong is how a refund
     *                   ends up journalled against money that was never there.
     */
    @Transactional
    public void refundIssued(Long walletId, Long bookingId, BigDecimal amount, boolean fromEscrow) {
        record(LedgerTransaction.of(LedgerEntryType.REFUND, bookingId,
                "refund:" + bookingId,
                "Refund for booking #" + bookingId,
                fromEscrow
                        ? system(LedgerAccount.ESCROW, amount.negate())
                        : wallet(walletId, amount.negate()),
                system(LedgerAccount.EXTERNAL, amount)));
    }

    /**
     * A booking paid from a platform wallet rather than a card.
     *
     * <p>Two transactions, not one: the payer's side is committed by the
     * booking context and the artist's side by the payment context, and forcing
     * them into a single entry would couple the two. {@code EXTERNAL} is the
     * hinge — the payer's money leaves the books here and the artist's payment
     * enters them in {@link #escrowPaymentReceived}, exactly as a card payment
     * does.
     */
    @Transactional
    public void walletPaymentMade(Long payerWalletId, Long bookingId, BigDecimal amount,
                                  String purpose) {
        record(LedgerTransaction.of(LedgerEntryType.WALLET_PAYMENT, bookingId,
                "wallet-payment:" + purpose + ":" + (bookingId == null ? payerWalletId : bookingId),
                purpose + " paid from wallet",
                wallet(payerWalletId, amount.negate()),
                system(LedgerAccount.EXTERNAL, amount)));
    }

    /**
     * Test-support funding, booked like any other arrival.
     *
     * <p>Only reachable from the test profile's reset endpoints. It exists so
     * that a suite run leaves the books consistent: a balance moved outside the
     * ledger would show up as a discrepancy on every reconciliation, and a
     * check that always complains is one nobody reads.
     *
     * <p>The key carries the amount, because a fixture funds the same wallet to
     * the same figure repeatedly across a run and each of those is the same
     * movement as far as the books are concerned.
     */
    @Transactional
    public void testWalletFunded(Long walletId, BigDecimal amount) {
        BigDecimal booked = transactions.walletBalance(walletId);
        BigDecimal delta = amount.subtract(booked);
        if (delta.signum() == 0) {
            return;
        }
        record(LedgerTransaction.of(LedgerEntryType.ADJUSTMENT, null,
                "test-funding:" + walletId + ":" + System.nanoTime(),
                "Test fixture funded wallet " + walletId + " to " + amount,
                system(LedgerAccount.EXTERNAL, delta.negate()),
                wallet(walletId, delta)));
    }

    private void record(LedgerTransaction transaction) {
        // Asked before inserting, not caught afterwards. Catching the
        // constraint violation looks equivalent and is not: the failed insert
        // marks the caller's transaction rollback-only, so everything else it
        // was doing — the wallet update this posting describes — dies with it.
        // The unique index stays as the backstop for a genuine race, where
        // failing loudly is the right outcome for a movement of money.
        if (transactions.findByIdempotencyKey(transaction.getIdempotencyKey()).isPresent()) {
            log.info("[Ledger] Movement {} is already on the books — ignoring the repeat",
                    transaction.getIdempotencyKey());
            return;
        }
        transactions.save(transaction);
    }
}
