package dev.sariiev.posswitch.api;

import dev.sariiev.posswitch.switching.PaymentSwitchService;
import dev.sariiev.posswitch.switching.PaymentSwitchService.Outcome;
import dev.sariiev.posswitch.switching.TransactionRepository;
import dev.sariiev.posswitch.switching.TransactionStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Stands in for the terminal-facing side of the switch. Real terminals usually talk ISO 8583 (or a
 * vendor protocol) too; REST keeps the demo easy to drive with curl.
 */
@RestController
@RequestMapping("/api/v1")
public class TerminalController {

    private final PaymentSwitchService paymentSwitch;
    private final TransactionRepository repository;

    public TerminalController(PaymentSwitchService paymentSwitch, TransactionRepository repository) {
        this.paymentSwitch = paymentSwitch;
        this.repository = repository;
    }

    /** 200 with the result (approved or not); 202 if an identical request is still in progress. */
    @PostMapping("/terminals/{terminalId}/sales")
    public ResponseEntity<SaleResponse> sale(
            @PathVariable @Pattern(regexp = "[A-Z0-9]{8}", message = "must be 8 characters A-Z/0-9") String terminalId,
            @Valid @RequestBody SaleRequest request) {
        Outcome outcome = paymentSwitch.authorize(terminalId,
                new PaymentSwitchService.Sale(request.stan(), request.pan(), request.amount(), request.currency()));
        HttpStatus status = outcome.transaction().getStatus() == TransactionStatus.PENDING ? HttpStatus.ACCEPTED : HttpStatus.OK;
        return ResponseEntity.status(status).body(SaleResponse.of(outcome.transaction(), outcome.duplicate()));
    }

    @GetMapping("/transactions")
    public List<SaleResponse> transactions() {
        return repository.findAllByOrderByCreatedAtDesc().stream().map(tx -> SaleResponse.of(tx, false)).toList();
    }

    @GetMapping("/transactions/{id}")
    public ResponseEntity<SaleResponse> transaction(@PathVariable UUID id) {
        return ResponseEntity.of(repository.findById(id).map(tx -> SaleResponse.of(tx, false)));
    }
}
