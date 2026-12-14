package dev.sariiev.posswitch.switching;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import dev.sariiev.posswitch.iso.Pans;
import dev.sariiev.posswitch.simulator.IssuerAuthorization;
import dev.sariiev.posswitch.simulator.IssuerSimulator;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.jpos.iso.ISOMsg;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.TestSocketUtils;

/**
 * The switch dies between "0200 sent" and "answer recorded": the row is left PENDING while the bank holds the
 * money. The recovery sweep must find it and reverse it.
 */
@SpringBootTest(properties = {
        "switch.issuer.timeout=400ms",
        "switch.pending-recovery-after=1s",
        "switch.reversal-retry-interval=200ms",
        "simulator.max-latency=50ms"
})
class AbandonedSaleRecoveryTest {

    private static final String CARD_OK = "4761739001010010";

    @DynamicPropertySource
    static void issuerPort(DynamicPropertyRegistry registry) {
        int port = TestSocketUtils.findAvailableTcpPort();
        registry.add("simulator.port", () -> port);
        registry.add("switch.issuer.port", () -> port);
    }

    @Autowired TransactionRepository repository;
    @Autowired IssuerConnection issuer;
    @Autowired IsoMessageFactory messages;
    @Autowired IssuerSimulator bank;
    @Autowired ReversalJob reversalJob;
    @Autowired Clock clock;

    @Test
    void saleLeftPendingByACrashIsReversedAndTheHoldReleased() {
        // Steps 1 and 2 of PaymentSwitchService.authorize - then the "crash": the answer is never recorded.
        Transaction tx = savePending("CRASH001");
        ISOMsg response = issuer.send(messages.financialRequest(tx, CARD_OK));
        assertThat(response.getString(39)).isEqualTo("00");
        assertThat(bankHolds("CRASH001")).singleElement()
                .extracting(IssuerAuthorization::status).isEqualTo(IssuerAuthorization.Status.APPROVED);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            Transaction recovered = repository.findById(tx.getId()).orElseThrow();
            assertThat(recovered.getStatus()).isEqualTo(TransactionStatus.REVERSED);
            assertThat(recovered.getResponseCode()).isEqualTo("91");
            assertThat(bankHolds("CRASH001")).singleElement()
                    .extracting(IssuerAuthorization::status).isEqualTo(IssuerAuthorization.Status.REVERSED);
        });
    }

    @Test
    void liveSaleStillWaitingForTheBankIsNotTouched() {
        Transaction tx = savePending("LIVE0001");

        reversalJob.recoverAbandonedSales();

        assertThat(repository.findById(tx.getId()).orElseThrow().getStatus()).isEqualTo(TransactionStatus.PENDING);
    }

    private Transaction savePending(String terminalId) {
        String hostStan = issuer.nextStan();
        return repository.saveAndFlush(Transaction.pending(terminalId, "000001", Pans.mask(CARD_OK), 1000, "EUR",
                hostStan, messages.rrn(hostStan), messages.transmissionDateTime(), clock.instant()));
    }

    private List<IssuerAuthorization> bankHolds(String terminalId) {
        return bank.ledger().stream().filter(a -> a.terminalId().equals(terminalId)).toList();
    }
}
