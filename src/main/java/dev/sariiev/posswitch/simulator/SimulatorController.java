package dev.sariiev.posswitch.simulator;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Demo-only view of the bank side. */
@RestController
@RequestMapping("/api/v1")
@ConditionalOnBooleanProperty("simulator.enabled")
@Tag(name = "Issuer simulator", description = "Demo-only view of the bank side")
public class SimulatorController {

    private final IssuerSimulator issuer;
    private final ReconciliationService reconciliation;

    public SimulatorController(IssuerSimulator issuer, ReconciliationService reconciliation) {
        this.issuer = issuer;
        this.reconciliation = reconciliation;
    }

    @Operation(summary = "Authorizations the simulated bank has recorded (holds and releases)")
    @GetMapping("/issuer/ledger")
    public List<IssuerAuthorization> ledger() {
        return issuer.ledger();
    }

    @Operation(summary = "Compare the switch's transactions with the bank's ledger, matched by RRN")
    @GetMapping("/reconciliation")
    public ReconciliationService.Report reconciliation() {
        return reconciliation.reconcile();
    }
}
