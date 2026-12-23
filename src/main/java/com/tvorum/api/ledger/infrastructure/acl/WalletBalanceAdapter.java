package com.tvorum.api.ledger.infrastructure.acl;

import com.tvorum.api.payment.infrastructure.persistence.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * The ledger's window into what the wallets actually hold.
 *
 * <p>Reconciliation is the one question that must cross this boundary: the
 * books are only worth keeping if something compares them against the money.
 * It asks for balances and nothing else — no wallet ever leaves this class, so
 * the ledger cannot start reasoning about a payment context concept.
 */
@Component("ledgerWalletBalanceAdapter")
@RequiredArgsConstructor
public class WalletBalanceAdapter {

    private final WalletRepository walletRepository;

    /** A wallet reduced to the two numbers reconciliation compares. */
    public record WalletBalances(Long walletId, BigDecimal available, BigDecimal pending) {
    }

    public List<WalletBalances> all() {
        return walletRepository.findAll().stream()
                .map(w -> new WalletBalances(w.getId(), nz(w.getAvailableBalance()), nz(w.getPendingBalance())))
                .toList();
    }

    public Optional<WalletBalances> byId(Long walletId) {
        return walletRepository.findById(walletId)
                .map(w -> new WalletBalances(w.getId(), nz(w.getAvailableBalance()), nz(w.getPendingBalance())));
    }

    private BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
