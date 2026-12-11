package dev.sariiev.posswitch.simulator;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Demo-only view of the bank side. */
@RestController
@RequestMapping("/api/v1")
@ConditionalOnBooleanProperty("simulator.enabled")
public class SimulatorController {

    private final IssuerSimulator issuer;
    private final ReconciliationService reconciliation;

    public SimulatorController(IssuerSimulator issuer, ReconciliationService reconciliation) {
        this.issuer = issuer;
        this.reconciliation = reconciliation;
    }

    @GetMapping("/issuer/ledger")
    public List<IssuerAuthorization> ledger() {
        return issuer.ledger();
    }

    @GetMapping("/reconciliation")
    public ReconciliationService.Report reconciliation() {
        return reconciliation.reconcile();
    }
}
