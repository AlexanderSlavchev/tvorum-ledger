package com.tvorum.api.ledger;

import com.tvorum.api.ledger.application.DoubleEntryLedger;
import com.tvorum.api.ledger.application.LedgerReconciliation;
import com.tvorum.api.ledger.application.LedgerReconciliation.Discrepancy;
import com.tvorum.api.ledger.domain.model.LedgerAccount;
import com.tvorum.api.ledger.infrastructure.persistence.LedgerTransactionRepository;
import com.tvorum.api.payment.domain.model.Wallet;
import com.tvorum.api.payment.infrastructure.persistence.WalletRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The books balance, and they can be checked against the money.
 *
 * <p>In the platform these scenarios run through the real booking and payment
 * flows over HTTP. Here the payment context is played by a few lines that move
 * a wallet's balances and tell the ledger about it, which is the contract the
 * ledger relies on.
 */
@SpringBootTest
@Transactional
@DisplayName("Double-entry ledger: every movement balances, and reconciliation proves it")
class DoubleEntryLedgerIT {

    private static final BigDecimal DEPOSIT = new BigDecimal("40.00");
    private static final BigDecimal BALANCE = new BigDecimal("160.00");
    private static final BigDecimal COMMISSION = new BigDecimal("10.00");
    private static final Long BOOKING = 1001L;

    @Autowired private DoubleEntryLedger ledger;
    @Autowired private LedgerReconciliation reconciliation;
    @Autowired private LedgerTransactionRepository transactions;
    @Autowired private WalletRepository wallets;
    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("Through a full booking life, the books agree with every balance")
    void the_books_reconcile_end_to_end() {
        Wallet artist = wallets.saveAndFlush(new Wallet());

        clientPays(artist, BOOKING);
        assertThat(reconciliation.check()).as("after payment").isEmpty();

        eventTakesPlace(artist, BOOKING);
        assertThat(reconciliation.check()).as("after escrow release and commission").isEmpty();

        assertThat(transactions.systemAccountBalanceForBooking(LedgerAccount.PLATFORM_REVENUE, BOOKING))
                .as("the commission landed in an account, not just out of one")
                .isEqualByComparingTo(COMMISSION);
        assertThat(transactions.walletBalance(artist.getId()))
                .as("deposit + balance - commission")
                .isEqualByComparingTo("190.00");

        artist.subtractFromAvailableBalance(new BigDecimal("190.00"));
        wallets.saveAndFlush(artist);
        ledger.payoutExecuted(artist.getId(), "po_test_1", new BigDecimal("190.00"));

        assertThat(reconciliation.check()).as("after payout").isEmpty();
        assertThat(transactions.walletBalance(artist.getId())).isEqualByComparingTo("0");
        assertThat(transactions.systemAccountBalance(LedgerAccount.EXTERNAL))
                .as("200 came in from the client, 190 went out to the artist's bank")
                .isEqualByComparingTo("-10.00");
    }

    @Test
    @DisplayName("The same movement recorded twice posts once")
    void a_repeated_movement_is_absorbed() {
        Wallet artist = wallets.saveAndFlush(new Wallet());
        clientPays(artist, BOOKING);
        long before = transactions.count();

        // Exactly what a retried payment webhook would do.
        ledger.escrowPaymentReceived(artist.getId(), BOOKING, DEPOSIT, BALANCE);

        assertThat(transactions.count()).isEqualTo(before);
        assertThat(reconciliation.check()).isEmpty();
    }

    @Test
    @DisplayName("A refund while the money is still held comes out of escrow")
    void a_refund_from_escrow_keeps_the_books_sound() {
        Wallet artist = wallets.saveAndFlush(new Wallet());
        clientPays(artist, BOOKING);

        artist.subtractFromPendingBalance(BALANCE);
        wallets.saveAndFlush(artist);
        ledger.refundIssued(artist.getId(), BOOKING, BALANCE, true);

        assertThat(reconciliation.check()).isEmpty();
        assertThat(transactions.systemAccountBalance(LedgerAccount.ESCROW)).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("Money moved behind the ledger's back is reported, with the exact amount")
    void a_silent_movement_is_caught() {
        Wallet artist = wallets.saveAndFlush(new Wallet());
        clientPays(artist, BOOKING);
        assertThat(reconciliation.checkWallet(artist.getId())).isEmpty();

        // The shape of a double escrow release: a balance changes and nothing
        // is written to the journal.
        artist.addToAvailableBalance(new BigDecimal("25.00"));
        wallets.saveAndFlush(artist);

        List<Discrepancy> found = reconciliation.checkWallet(artist.getId());
        assertThat(found).hasSize(1);
        assertThat(found.get(0).subject()).isEqualTo("wallet:" + artist.getId());
        assertThat(found.get(0).difference()).isEqualByComparingTo("25.00");
    }

    @Test
    @DisplayName("An unreleased hold shows up as escrow disagreeing with pending balances")
    void escrow_is_checked_against_pending_balances() {
        Wallet artist = wallets.saveAndFlush(new Wallet());
        clientPays(artist, BOOKING);

        // The wallet says the hold was released; the books were never told.
        artist.subtractFromPendingBalance(BALANCE);
        artist.addToAvailableBalance(BALANCE);
        wallets.saveAndFlush(artist);

        assertThat(reconciliation.check())
                .extracting(Discrepancy::subject)
                .contains("account:ESCROW", "wallet:" + artist.getId());
    }

    @Test
    @DisplayName("A row written around the application is found")
    void an_unbalanced_row_inserted_by_hand_is_caught() {
        jdbc.update("INSERT INTO ledger_transactions (public_id, type, idempotency_key, description, created_at) "
                + "VALUES ('by-hand', 'ADJUSTMENT', 'repair-script:1', 'hand-edited', CURRENT_TIMESTAMP)");
        Long id = jdbc.queryForObject(
                "SELECT id FROM ledger_transactions WHERE idempotency_key = 'repair-script:1'", Long.class);
        jdbc.update("INSERT INTO ledger_postings (transaction_id, account, amount) VALUES (?, 'EXTERNAL', -50.00)", id);
        jdbc.update("INSERT INTO ledger_postings (transaction_id, account, amount) VALUES (?, 'ESCROW', 70.00)", id);

        assertThat(transactions.findUnbalancedTransactionIds()).containsExactly(id);
        assertThat(reconciliation.check())
                .extracting(Discrepancy::subject)
                .contains("transaction:" + id);
    }

    // The payment context, reduced to what it does to a wallet.

    private void clientPays(Wallet artist, Long bookingId) {
        artist.addToAvailableBalance(DEPOSIT);
        artist.addToPendingBalance(BALANCE);
        wallets.saveAndFlush(artist);
        ledger.escrowPaymentReceived(artist.getId(), bookingId, DEPOSIT, BALANCE);
    }

    private void eventTakesPlace(Wallet artist, Long bookingId) {
        artist.subtractFromPendingBalance(BALANCE);
        artist.addToAvailableBalance(BALANCE);
        artist.subtractFromAvailableBalance(COMMISSION);
        wallets.saveAndFlush(artist);
        ledger.escrowReleased(artist.getId(), bookingId, BALANCE);
        ledger.platformFeeCharged(artist.getId(), bookingId, COMMISSION);
    }
}
