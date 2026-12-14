package dev.sariiev.posswitch.switching;

import static dev.sariiev.posswitch.iso.IsoSpec.AUTH_CODE;
import static dev.sariiev.posswitch.iso.IsoSpec.RESPONSE_CODE;

import dev.sariiev.posswitch.iso.Money;
import dev.sariiev.posswitch.iso.Pans;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.jpos.iso.ISOMsg;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The authorization flow of a card-present sale:
 * <ol>
 *   <li>Insert a PENDING row (with our STAN and RRN) - the unique (terminal, STAN) constraint rejects duplicates.</li>
 *   <li>Call the issuer OUTSIDE any database transaction (never hold a DB transaction open during network I/O).</li>
 *   <li>Record APPROVED / DECLINED - or, if there is no answer, REVERSAL_PENDING (unknown, never "failed").</li>
 * </ol>
 */
@Service
public class PaymentSwitchService {

    private static final Logger log = LoggerFactory.getLogger(PaymentSwitchService.class);

    private final TransactionRepository repository;
    private final IssuerConnection issuer;
    private final IsoMessageFactory messages;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public PaymentSwitchService(TransactionRepository repository, IssuerConnection issuer, IsoMessageFactory messages,
                                TransactionTemplate transactionTemplate, Clock clock) {
        this.repository = repository;
        this.issuer = issuer;
        this.messages = messages;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    public record Sale(String terminalStan, String pan, BigDecimal amount, String currency) {
    }

    public record Outcome(Transaction transaction, boolean duplicate) {
    }

    public Outcome authorize(String terminalId, Sale sale) {
        Pans.requireValid(sale.pan());
        long amountMinor = Money.toMinorUnits(sale.amount());
        Money.numericCurrency(sale.currency()); // validates the currency
        String hostStan = issuer.nextStan();
        Transaction tx = Transaction.pending(terminalId, sale.terminalStan(), Pans.mask(sale.pan()), amountMinor,
                sale.currency(), hostStan, messages.rrn(hostStan), messages.transmissionDateTime(), clock.instant());
        try {
            tx = repository.saveAndFlush(tx);
        } catch (DataIntegrityViolationException e) {
            return duplicateOf(tx, e);
        }

        ISOMsg request = messages.financialRequest(tx, sale.pan());
        try {
            ISOMsg response = issuer.send(request);
            Transaction done = update(tx.getId(),
                    t -> t.completed(response.getString(RESPONSE_CODE), response.getString(AUTH_CODE), clock.instant()));
            log.info("Sale terminal={} stan={} rrn={} pan={} amount={} {} -> {} ({})", terminalId, sale.terminalStan(),
                    done.getRrn(), done.getMaskedPan(), sale.amount(), sale.currency(), done.getStatus(), done.getResponseCode());
            return new Outcome(done, false);
        } catch (IssuerUnavailableException e) {
            log.warn("Sale terminal={} stan={} rrn={}: {} - outcome UNKNOWN, scheduling reversal",
                    terminalId, sale.terminalStan(), tx.getRrn(), e.getMessage());
            return new Outcome(update(tx.getId(), t -> t.reversalPending(clock.instant())), false);
        }
    }

    /** Same (terminal, STAN) again: return what we already know - never send it to the bank a second time. */
    private Outcome duplicateOf(Transaction retry, DataIntegrityViolationException cause) {
        String terminalId = retry.getTerminalId();
        String stan = retry.getTerminalStan();
        Transaction existing = findWinner(terminalId, stan).orElseThrow(() -> cause);
        if (!existing.isSameSaleAs(retry)) {
            throw new IdempotencyConflictException(terminalId, stan);
        }
        log.info("Duplicate request terminal={} stan={} -> returning stored {}", terminalId, stan, existing.getStatus());
        return new Outcome(existing, true);
    }

    /** The concurrent winner may not have committed yet when we hit the constraint - look again briefly. */
    private Optional<Transaction> findWinner(String terminalId, String stan) {
        for (int attempt = 0; attempt < 10; attempt++) {
            Optional<Transaction> winner = repository.findByTerminalIdAndTerminalStan(terminalId, stan);
            if (winner.isPresent()) {
                return winner;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return Optional.empty();
    }

    private Transaction update(UUID id, Consumer<Transaction> change) {
        try {
            return transactionTemplate.execute(status -> {
                Transaction tx = repository.findById(id).orElseThrow();
                change.accept(tx);
                return tx;
            });
        } catch (IllegalStateException | OptimisticLockingFailureException e) {
            // Only if this request was stuck far past the timeout: ReversalJob already took the row over. It wins.
            Transaction tx = repository.findById(id).orElseThrow();
            log.warn("Transaction {} is already {} - result not recorded", id, tx.getStatus());
            return tx;
        }
    }
}
