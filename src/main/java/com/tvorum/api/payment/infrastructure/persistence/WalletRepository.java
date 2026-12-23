package com.tvorum.api.payment.infrastructure.persistence;

import com.tvorum.api.payment.domain.model.Wallet;
import org.springframework.data.jpa.repository.JpaRepository;

/** Stand-in for the payment context's repository; see {@link Wallet}. */
public interface WalletRepository extends JpaRepository<Wallet, Long> {
}
