package dev.sariiev.posswitch.switching;

import static dev.sariiev.posswitch.iso.IsoSpec.RC_APPROVED;
import static dev.sariiev.posswitch.iso.IsoSpec.RC_ISSUER_UNAVAILABLE;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/**
 * One card sale as the switch sees it.
 *
 * <p>Idempotency: a terminal identifies its own request by (terminal id, terminal STAN). The unique constraint
 * makes the database - not application code - decide which of two concurrent duplicates wins.
 */
@Entity
@Table(name = "pos_transaction",
        uniqueConstraints = @UniqueConstraint(name = "uk_terminal_stan", columnNames = {"terminal_id", "terminal_stan"}),
        indexes = {@Index(name = "ix_status", columnList = "status"), @Index(name = "ix_rrn", columnList = "rrn")})
public class Transaction {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "terminal_id", nullable = false, length = 8)
    private String terminalId;

    @Column(name = "terminal_stan", nullable = false, length = 6)
    private String terminalStan;

    /** First 6 + last 4 only - the full PAN is never stored (PCI DSS). */
    @Column(nullable = false, length = 19)
    private String maskedPan;

    @Column(nullable = false)
    private long amountMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TransactionStatus status;

    /** Our references for the issuer leg - generated and saved BEFORE the call, so we can always ask about it. */
    @Column(nullable = false, length = 6)
    private String hostStan;

    @Column(nullable = false, length = 12)
    private String rrn;

    @Column(nullable = false, length = 10)
    private String transmissionDateTime;

    @Column(length = 2)
    private String responseCode;

    @Column(length = 6)
    private String authCode;

    private int reversalAttempts;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Transaction() {
        // JPA
    }

    static Transaction pending(String terminalId, String terminalStan, String maskedPan, long amountMinor,
                               String currency, String hostStan, String rrn, String transmissionDateTime, Instant now) {
        Transaction tx = new Transaction();
        tx.terminalId = terminalId;
        tx.terminalStan = terminalStan;
        tx.maskedPan = maskedPan;
        tx.amountMinor = amountMinor;
        tx.currency = currency;
        tx.hostStan = hostStan;
        tx.rrn = rrn;
        tx.transmissionDateTime = transmissionDateTime;
        tx.status = TransactionStatus.PENDING;
        tx.createdAt = now;
        tx.updatedAt = now;
        return tx;
    }

    /**
     * A retry with the same (terminal, STAN) must be the same sale; anything else is a terminal bug -> 409.
     * Compares the masked PAN: good enough to catch a different card, and the full PAN is never stored.
     */
    boolean isSameSaleAs(Transaction other) {
        return maskedPan.equals(other.maskedPan) && amountMinor == other.amountMinor && currency.equals(other.currency);
    }

    void completed(String responseCode, String authCode, Instant now) {
        requireStatus(TransactionStatus.PENDING);
        this.responseCode = responseCode;
        this.status = RC_APPROVED.equals(responseCode) ? TransactionStatus.APPROVED : TransactionStatus.DECLINED;
        this.authCode = RC_APPROVED.equals(responseCode) ? authCode : null;
        this.updatedAt = now;
    }

    /** Unknown outcome: decline at the till (91 = issuer unavailable) and undo whatever the bank may have done. */
    void reversalPending(Instant now) {
        requireStatus(TransactionStatus.PENDING);
        this.responseCode = RC_ISSUER_UNAVAILABLE;
        this.status = TransactionStatus.REVERSAL_PENDING;
        this.updatedAt = now;
    }

    void reversalAttemptFailed(Instant now) {
        requireStatus(TransactionStatus.REVERSAL_PENDING);
        this.reversalAttempts++;
        this.updatedAt = now;
    }

    void reversed(Instant now) {
        requireStatus(TransactionStatus.REVERSAL_PENDING);
        this.reversalAttempts++;
        this.status = TransactionStatus.REVERSED;
        this.updatedAt = now;
    }

    private void requireStatus(TransactionStatus expected) {
        if (status != expected) {
            throw new IllegalStateException("Transaction " + id + " is " + status + ", expected " + expected);
        }
    }

    public UUID getId() { return id; }
    public String getTerminalId() { return terminalId; }
    public String getTerminalStan() { return terminalStan; }
    public String getMaskedPan() { return maskedPan; }
    public long getAmountMinor() { return amountMinor; }
    public String getCurrency() { return currency; }
    public TransactionStatus getStatus() { return status; }
    public String getHostStan() { return hostStan; }
    public String getRrn() { return rrn; }
    public String getTransmissionDateTime() { return transmissionDateTime; }
    public String getResponseCode() { return responseCode; }
    public String getAuthCode() { return authCode; }
    public int getReversalAttempts() { return reversalAttempts; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
