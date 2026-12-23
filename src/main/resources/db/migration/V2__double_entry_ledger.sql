-- Double-entry journal.
--
-- The existing ledger_entries table is a list of things that happened to one
-- wallet: a row says "-10 platform fee" and nothing says where the ten went.
-- With one side recorded there is no sum that must come out to zero, so no
-- arithmetic can reject a wrong entry — which is why an escrow release could
-- run twice, a commission could go uncharged, and a refund could be journalled
-- for money that never came back, none of it tripping anything. Those were
-- three separate findings with one cause.
--
-- ledger_entries is left in place and still written: every report, the admin
-- dashboard and the artist's transaction list read it. This is the parallel
-- book that can be checked.

CREATE TABLE ledger_transactions (
    id                bigserial PRIMARY KEY,
    public_id         varchar(36)  NOT NULL UNIQUE,
    type              varchar(40)  NOT NULL,
    booking_id        bigint,
    -- What makes a movement itself. Unique, so a retried webhook or a
    -- scheduler that fires twice collides here rather than posting again.
    idempotency_key   varchar(120) NOT NULL UNIQUE,
    description       varchar(500),
    created_at        timestamp(6) NOT NULL
);

CREATE TABLE ledger_postings (
    id             bigserial PRIMARY KEY,
    transaction_id bigint       NOT NULL REFERENCES ledger_transactions(id) ON DELETE CASCADE,
    account        varchar(32)  NOT NULL,
    -- Set only for WALLET postings; system accounts hold no wallet.
    wallet_id      bigint,
    amount         numeric(19,2) NOT NULL,
    CONSTRAINT ledger_postings_amount_nonzero CHECK (amount <> 0),
    CONSTRAINT ledger_postings_wallet_presence CHECK (
        (account = 'WALLET' AND wallet_id IS NOT NULL)
        OR (account <> 'WALLET' AND wallet_id IS NULL))
);

CREATE INDEX idx_ledger_postings_transaction ON ledger_postings (transaction_id);
CREATE INDEX idx_ledger_postings_wallet ON ledger_postings (wallet_id) WHERE wallet_id IS NOT NULL;
CREATE INDEX idx_ledger_transactions_booking ON ledger_transactions (booking_id) WHERE booking_id IS NOT NULL;

-- Opening balances.
--
-- Reconciliation compares the sum of a wallet's postings against its balance,
-- so a book that starts empty would report every existing wallet as wrong on
-- day one. Standard practice applies: open the books by posting what is
-- already there against an OPENING_BALANCE account. Nothing is reconstructed
-- from history — those movements happened before there was a second side to
-- record, and inventing one would be worse than admitting the book starts here.
INSERT INTO ledger_transactions (public_id, type, booking_id, idempotency_key, description, created_at)
SELECT gen_random_uuid()::text,
       'ADJUSTMENT',
       NULL,
       'opening-balance:wallet:' || w.id,
       'Opening balance at the introduction of double-entry bookkeeping',
       now()
FROM wallets w
WHERE COALESCE(w.available_balance, 0) <> 0 OR COALESCE(w.pending_balance, 0) <> 0;

-- Available balance sits in the wallet's own account.
INSERT INTO ledger_postings (transaction_id, account, wallet_id, amount)
SELECT t.id, 'WALLET', w.id, w.available_balance
FROM wallets w
JOIN ledger_transactions t ON t.idempotency_key = 'opening-balance:wallet:' || w.id
WHERE COALESCE(w.available_balance, 0) <> 0;

-- Pending balance is money held in escrow for this wallet's bookings.
INSERT INTO ledger_postings (transaction_id, account, wallet_id, amount)
SELECT t.id, 'ESCROW', NULL, w.pending_balance
FROM wallets w
JOIN ledger_transactions t ON t.idempotency_key = 'opening-balance:wallet:' || w.id
WHERE COALESCE(w.pending_balance, 0) <> 0;

-- And the counter-side, so each opening transaction balances.
INSERT INTO ledger_postings (transaction_id, account, wallet_id, amount)
SELECT t.id, 'OPENING_BALANCE', NULL,
       -(COALESCE(w.available_balance, 0) + COALESCE(w.pending_balance, 0))
FROM wallets w
JOIN ledger_transactions t ON t.idempotency_key = 'opening-balance:wallet:' || w.id
WHERE COALESCE(w.available_balance, 0) <> 0 OR COALESCE(w.pending_balance, 0) <> 0;
