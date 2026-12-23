package com.tvorum.api.ledger;

import com.tvorum.api.ledger.domain.model.LedgerAccount;
import com.tvorum.api.ledger.domain.model.LedgerEntryType;
import com.tvorum.api.ledger.domain.model.LedgerPosting;
import com.tvorum.api.ledger.domain.model.LedgerTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static com.tvorum.api.ledger.domain.model.LedgerTransaction.system;
import static com.tvorum.api.ledger.domain.model.LedgerTransaction.wallet;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The invariants of a movement, checked without a database or a container:
 * the model refuses to be built in a state the books could not explain.
 */
@DisplayName("A ledger transaction")
class LedgerTransactionTest {

    private static BigDecimal eur(String amount) {
        return new BigDecimal(amount);
    }

    @Test
    @DisplayName("balances when what one account gives, the others receive")
    void a_balanced_movement_is_built() {
        LedgerTransaction payment = LedgerTransaction.of(
                LedgerEntryType.DEPOSIT_RECEIVED, 42L, "escrow-payment:42", "Client payment",
                system(LedgerAccount.EXTERNAL, eur("-200.00")),
                wallet(7L, eur("40.00")),
                system(LedgerAccount.ESCROW, eur("160.00")));

        assertThat(payment.getPostings()).hasSize(3);
        assertThat(payment.getPostings().stream().map(LedgerPosting::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("0");
        assertThat(payment.getPublicId()).isNotBlank();
        assertThat(payment.getPostings()).allSatisfy(p -> assertThat(p.getTransaction()).isSameAs(payment));
    }

    @Test
    @DisplayName("cannot create money: postings that do not sum to zero are rejected")
    void an_unbalanced_movement_cannot_be_built() {
        assertThatThrownBy(() -> LedgerTransaction.of(
                LedgerEntryType.ADJUSTMENT, null, "test:unbalanced", "invented money",
                system(LedgerAccount.EXTERNAL, eur("-100.00")),
                wallet(1L, eur("150.00"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("do not balance");
    }

    @Test
    @DisplayName("has at least two sides")
    void a_single_sided_movement_is_rejected() {
        assertThatThrownBy(() -> LedgerTransaction.of(
                LedgerEntryType.ADJUSTMENT, null, "test:one-sided", "half a movement",
                wallet(1L, eur("10.00"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least two sides");
    }

    @Test
    @DisplayName("needs an idempotency key")
    void a_movement_without_a_key_is_rejected() {
        assertThatThrownBy(() -> LedgerTransaction.of(
                LedgerEntryType.PAYOUT, null, " ", "no key",
                wallet(1L, eur("-10.00")),
                system(LedgerAccount.EXTERNAL, eur("10.00"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("idempotency key");
    }

    @Test
    @DisplayName("does not expose its postings for editing")
    void postings_are_read_only() {
        LedgerTransaction payout = LedgerTransaction.of(
                LedgerEntryType.PAYOUT, null, "payout:abc", "Payout",
                wallet(1L, eur("-10.00")),
                system(LedgerAccount.EXTERNAL, eur("10.00")));

        assertThatThrownBy(() -> payout.getPostings().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("rejects a posting of nothing")
    void a_zero_posting_is_rejected() {
        assertThatThrownBy(() -> wallet(1L, eur("0.00")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("rejects a wallet posting that names no wallet")
    void a_wallet_posting_names_its_wallet() {
        assertThatThrownBy(() -> wallet(null, eur("5.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must name the wallet");
    }

    @Test
    @DisplayName("rejects a system account posing as a wallet account")
    void the_wallet_account_is_not_a_system_account() {
        assertThatThrownBy(() -> system(LedgerAccount.WALLET, eur("5.00")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("refuses to round: an amount finer than a cent is an error, not a guess")
    void sub_cent_amounts_are_rejected() {
        assertThatThrownBy(() -> wallet(1L, eur("10.005")))
                .isInstanceOf(ArithmeticException.class);
    }
}
