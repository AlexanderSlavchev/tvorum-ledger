package com.tvorum.api.ledger.domain.model;

public enum LedgerEntryType {
    DEPOSIT_RECEIVED,
    FINAL_PAYMENT_RECEIVED,
    PLATFORM_FEE,
    PAYOUT,
    REFUND,
    ADJUSTMENT,
    HOLD,
    RELEASE_HOLD,
    /**
     * Funds spent from the wallet inside the platform — paying a booking from
     * balance, or buying a membership. Distinct from PAYOUT, which is a
     * cash-out to a bank via Stripe Connect. Both debit available balance, but
     * only PAYOUT leaves the platform.
     */
    WALLET_PAYMENT
}
