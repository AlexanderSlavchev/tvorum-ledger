-- Stand-in for the payment context's wallets table, reduced to the two
-- balances the ledger reconciles against. In the full platform this table has
-- more columns and belongs to another module.
CREATE TABLE wallets (
    id                bigserial PRIMARY KEY,
    available_balance numeric(19,2) NOT NULL DEFAULT 0,
    pending_balance   numeric(19,2) NOT NULL DEFAULT 0
);
