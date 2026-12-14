package dev.sariiev.posswitch.switching;

import static dev.sariiev.posswitch.iso.IsoSpec.RC_APPROVED;
import static dev.sariiev.posswitch.iso.IsoSpec.RESPONSE_CODE;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Consumer;
import org.jpos.iso.ISOMsg;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Store-and-forward reversals: keeps sending 0400 until the issuer acknowledges it with 0410/00.
 * Safe to repeat - the issuer treats reversals idempotently (same RRN).
 *
 * <p>Before that, it recovers <b>abandoned</b> sales: rows still PENDING long after the issuer timeout. That
 * happens when the switch crashed (or lost its DB connection) after sending the 0200 but before recording the
 * answer. The bank may have approved, so the outcome is unknown - and unknown means reverse.
 *
 * <p>With several switch instances, claim rows with SELECT ... FOR UPDATE SKIP LOCKED (or a lease column)
 * so two instances don't work on the same reversal at once.
 */
@Component
public class ReversalJob {

    private static final Logger log = LoggerFactory.getLogger(ReversalJob.class);

    private final TransactionRepository repository;
    private final IssuerConnection issuer;
    private final IsoMessageFactory messages;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final Duration pendingRecoveryAfter;

    public ReversalJob(TransactionRepository repository, IssuerConnection issuer, IsoMessageFactory messages,
                       TransactionTemplate transactionTemplate, Clock clock, SwitchProperties props) {
        // A live request may sit in PENDING for up to the issuer timeout: never take it over before that.
        if (props.pendingRecoveryAfter().compareTo(props.issuer().timeout()) <= 0) {
            throw new IllegalStateException("switch.pending-recovery-after (" + props.pendingRecoveryAfter()
                    + ") must be longer than switch.issuer.timeout (" + props.issuer().timeout() + ")");
        }
        this.repository = repository;
        this.issuer = issuer;
        this.messages = messages;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.pendingRecoveryAfter = props.pendingRecoveryAfter();
    }

    @Scheduled(fixedDelayString = "${switch.reversal-retry-interval:2s}")
    public void sendPendingReversals() {
        recoverAbandonedSales();
        for (Transaction tx : repository.findTop50ByStatusOrderByCreatedAtAsc(TransactionStatus.REVERSAL_PENDING)) {
            try {
                ISOMsg response = issuer.send(messages.reversalRequest(tx, issuer.nextStan()));
                if (RC_APPROVED.equals(response.getString(RESPONSE_CODE))) {
                    update(tx, t -> t.reversed(clock.instant()));
                    log.info("Reversed rrn={} terminal={} amount={} after {} attempt(s)",
                            tx.getRrn(), tx.getTerminalId(), tx.getAmountMinor(), tx.getReversalAttempts() + 1);
                } else {
                    update(tx, t -> t.reversalAttemptFailed(clock.instant()));
                    log.warn("Reversal rrn={} refused with {} - will retry", tx.getRrn(), response.getString(RESPONSE_CODE));
                }
            } catch (IssuerUnavailableException e) {
                update(tx, t -> t.reversalAttemptFailed(clock.instant()));
                log.warn("Reversal rrn={} not acknowledged ({}) - will retry", tx.getRrn(), e.getMessage());
            }
        }
    }

    /** PENDING for longer than any live request can take: nobody will ever record its answer - reverse it. */
    void recoverAbandonedSales() {
        Instant cutoff = clock.instant().minus(pendingRecoveryAfter);
        for (Transaction stale : repository.findTop50ByStatusAndCreatedAtBeforeOrderByCreatedAtAsc(TransactionStatus.PENDING, cutoff)) {
            try {
                update(stale, t -> t.reversalPending(clock.instant()));
                log.warn("Abandoned sale rrn={} still PENDING since {} - outcome UNKNOWN, scheduling reversal",
                        stale.getRrn(), stale.getCreatedAt());
            } catch (IllegalStateException | OptimisticLockingFailureException e) {
                log.info("Sale rrn={} completed while being recovered - leaving it as is", stale.getRrn());
            }
        }
    }

    private void update(Transaction tx, Consumer<Transaction> change) {
        transactionTemplate.executeWithoutResult(status ->
                repository.findById(tx.getId()).ifPresent(change));
    }
}
