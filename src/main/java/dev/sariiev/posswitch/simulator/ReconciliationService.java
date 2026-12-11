package dev.sariiev.posswitch.simulator;

import dev.sariiev.posswitch.iso.Money;
import dev.sariiev.posswitch.switching.Transaction;
import dev.sariiev.posswitch.switching.TransactionRepository;
import dev.sariiev.posswitch.switching.TransactionStatus;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.stereotype.Service;

/**
 * End-of-day check: does the switch agree with the bank about which sales took money?
 *
 * <p>In production the bank side comes from the acquirer's clearing/settlement file, matched by RRN.
 * Here we read the simulator's ledger directly. A mismatch while a reversal is still pending is expected;
 * one that persists after the reversal job has run is an incident.
 */
@Service
@ConditionalOnBooleanProperty("simulator.enabled")
public class ReconciliationService {

    private final TransactionRepository repository;
    private final IssuerSimulator issuer;

    public ReconciliationService(TransactionRepository repository, IssuerSimulator issuer) {
        this.repository = repository;
        this.issuer = issuer;
    }

    public record Mismatch(String rrn, String terminalId, String switchStatus, String issuerStatus,
                           BigDecimal amount, String explanation) {
    }

    public record Report(int switchTransactions, BigDecimal switchApprovedTotal, BigDecimal issuerHeldTotal,
                         boolean balanced, List<Mismatch> mismatches) {
    }

    public Report reconcile() {
        Map<String, IssuerAuthorization> bankSide = new HashMap<>();
        issuer.ledger().forEach(a -> bankSide.put(a.rrn(), a));

        List<Transaction> switchSide = repository.findAll();
        List<Mismatch> mismatches = new ArrayList<>();
        long switchApproved = 0;
        long issuerHeld = 0;

        for (Transaction tx : switchSide) {
            IssuerAuthorization auth = bankSide.remove(tx.getRrn());
            boolean switchCharged = tx.getStatus() == TransactionStatus.APPROVED;
            boolean bankCharged = auth != null && auth.status() == IssuerAuthorization.Status.APPROVED;
            if (switchCharged) {
                switchApproved += tx.getAmountMinor();
            }
            if (bankCharged) {
                issuerHeld += auth.amountMinor();
            }
            if (switchCharged != bankCharged) {
                mismatches.add(new Mismatch(tx.getRrn(), tx.getTerminalId(), tx.getStatus().name(),
                        auth == null ? "NOT_FOUND" : auth.status().name(), Money.fromMinorUnits(tx.getAmountMinor()),
                        bankCharged
                                ? "Cardholder's money is held but the sale was declined at the till - reversal "
                                        + (tx.getStatus() == TransactionStatus.REVERSAL_PENDING ? "still pending" : "missing")
                                : "Switch approved a sale the bank has no hold for"));
            }
        }
        for (IssuerAuthorization orphan : bankSide.values()) {
            if (orphan.status() == IssuerAuthorization.Status.APPROVED) {
                issuerHeld += orphan.amountMinor();
                mismatches.add(new Mismatch(orphan.rrn(), orphan.terminalId(), "NOT_FOUND", orphan.status().name(),
                        Money.fromMinorUnits(orphan.amountMinor()), "Bank holds money for a sale the switch never recorded"));
            }
        }
        return new Report(switchSide.size(), Money.fromMinorUnits(switchApproved), Money.fromMinorUnits(issuerHeld),
                mismatches.isEmpty(), mismatches);
    }
}
