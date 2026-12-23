package com.tvorum.api.ledger.domain.model;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * A movement of money, recorded from every side at once.
 *
 * <p>The invariant is the class: postings must sum to zero, and the constructor
 * is the only way in, so an unbalanced transaction cannot be built — let alone
 * stored. That is the difference between this and the journal it joins. The old
 * one recorded what happened to one wallet; nothing said where the money came
 * from or went, so no arithmetic could contradict a wrong entry. Every defect
 * the payments audit found was of exactly that shape: money moved and the books
 * had no way to notice.
 *
 * <p>Idempotency is a column, not a convention. {@code idempotencyKey} is
 * unique in the database, so the second attempt at the same movement fails on
 * insert rather than on a caller remembering to check first.
 */
@Entity
@Table(name = "ledger_transactions")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LedgerTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true, length = 36)
    private String publicId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 40)
    private LedgerEntryType type;

    @Column(name = "booking_id")
    private Long bookingId;

    /**
     * What makes this movement itself and not another. Unique, so a retried
     * webhook, a double-clicked button or a scheduler that runs twice produce a
     * constraint violation instead of a second set of postings.
     */
    @Column(name = "idempotency_key", nullable = false, unique = true, length = 120)
    private String idempotencyKey;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @OneToMany(mappedBy = "transaction", cascade = CascadeType.ALL, orphanRemoval = true,
            fetch = FetchType.LAZY)
    private List<LedgerPosting> postings = new ArrayList<>();

    private LedgerTransaction(LedgerEntryType type, Long bookingId, String idempotencyKey,
                              String description, List<LedgerPosting> postings) {
        if (postings == null || postings.size() < 2) {
            throw new IllegalArgumentException(
                    "A movement has at least two sides — one account gives, another receives");
        }
        BigDecimal sum = postings.stream()
                .map(LedgerPosting::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (sum.signum() != 0) {
            throw new IllegalArgumentException(
                    "Postings do not balance: they sum to " + sum + ". Money cannot be created or "
                            + "destroyed by a ledger entry, only moved.");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("Every movement needs an idempotency key");
        }

        this.publicId = UUID.randomUUID().toString();
        this.type = type;
        this.bookingId = bookingId;
        this.idempotencyKey = idempotencyKey;
        this.description = description;
        this.createdAt = LocalDateTime.now();
        this.postings = new ArrayList<>(postings);
        this.postings.forEach(p -> p.attachTo(this));
    }

    /**
     * Records a movement.
     *
     * @param idempotencyKey what makes this movement unique — typically the
     *                       operation and the booking, e.g. {@code escrow-release:42}
     */
    public static LedgerTransaction of(LedgerEntryType type, Long bookingId, String idempotencyKey,
                                       String description, LedgerPosting... postings) {
        return new LedgerTransaction(type, bookingId, idempotencyKey, description,
                Arrays.asList(postings));
    }

    /** A signed posting to a specific wallet. */
    public static LedgerPosting wallet(Long walletId, BigDecimal amount) {
        return new LedgerPosting(LedgerAccount.WALLET, walletId, amount);
    }

    /** A signed posting to one of the system accounts. */
    public static LedgerPosting system(LedgerAccount account, BigDecimal amount) {
        return new LedgerPosting(account, null, amount);
    }

    public List<LedgerPosting> getPostings() {
        return Collections.unmodifiableList(postings);
    }
}
