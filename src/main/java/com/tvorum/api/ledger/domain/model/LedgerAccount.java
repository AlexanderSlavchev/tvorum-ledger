package com.tvorum.api.ledger.domain.model;

/**
 * The accounts money can sit in.
 *
 * <p>The journal before this one was a list of things that happened to a single
 * wallet: a row said "-10 commission" and nothing said where the ten went. With
 * only one side recorded there is no sum that must come out to zero, so no
 * arithmetic could reject an impossible state — which is why an escrow release
 * could run twice, a commission could go uncharged, and a refund could be
 * journalled for money that never came back, all without tripping anything.
 *
 * <p>Four accounts are enough to describe every movement this platform makes:
 *
 * <ul>
 *   <li>{@link #WALLET} — one per artist wallet, holding their available
 *       balance. The only account type that names a specific holder.</li>
 *   <li>{@link #ESCROW} — money taken from a client and owed to an artist once
 *       the event happens. Mirrors the wallets' pending balances.</li>
 *   <li>{@link #PLATFORM_REVENUE} — commission, once earned.</li>
 *   <li>{@link #EXTERNAL} — everything outside the platform: card networks,
 *       bank payouts, refunds going back. Money "appearing" is money leaving
 *       this account, which is what keeps a card payment balanced.</li>
 *   <li>{@link #OPENING_BALANCE} — the counter-account for what existed before
 *       double entry did. Used once, by the migration.</li>
 * </ul>
 */
public enum LedgerAccount {

    WALLET,
    ESCROW,
    PLATFORM_REVENUE,
    EXTERNAL,
    OPENING_BALANCE;

    /** Whether a posting to this account must name a wallet. */
    public boolean requiresWallet() {
        return this == WALLET;
    }
}
