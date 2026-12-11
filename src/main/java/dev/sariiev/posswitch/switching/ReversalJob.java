package dev.sariiev.posswitch.switching;

import static dev.sariiev.posswitch.iso.IsoSpec.RC_APPROVED;
import static dev.sariiev.posswitch.iso.IsoSpec.RESPONSE_CODE;

import java.time.Clock;
import java.util.function.Consumer;
import org.jpos.iso.ISOMsg;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Store-and-forward reversals: keeps sending 0400 until the issuer acknowledges it with 0410/00.
 * Safe to repeat - the issuer treats reversals idempotently (same RRN).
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

    public ReversalJob(TransactionRepository repository, IssuerConnection issuer, IsoMessageFactory messages,
                       TransactionTemplate transactionTemplate, Clock clock) {
        this.repository = repository;
        this.issuer = issuer;
        this.messages = messages;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${switch.reversal-retry-interval:2s}")
    public void sendPendingReversals() {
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

    private void update(Transaction tx, Consumer<Transaction> change) {
        transactionTemplate.executeWithoutResult(status ->
                repository.findById(tx.getId()).ifPresent(change));
    }
}
