package dev.sariiev.posswitch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.sariiev.posswitch.simulator.IssuerAuthorization;
import dev.sariiev.posswitch.simulator.IssuerSimulator;
import dev.sariiev.posswitch.simulator.ReconciliationService;
import dev.sariiev.posswitch.switching.PaymentSwitchService;
import dev.sariiev.posswitch.switching.PaymentSwitchService.Outcome;
import dev.sariiev.posswitch.switching.PaymentSwitchService.Sale;
import dev.sariiev.posswitch.switching.Transaction;
import dev.sariiev.posswitch.switching.TransactionRepository;
import dev.sariiev.posswitch.switching.TransactionStatus;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.TestSocketUtils;
import org.springframework.test.web.servlet.MockMvc;

/**
 * End to end over a real TCP socket: switch -> ISO 8583 -> issuer simulator. Each test uses its own terminal id.
 */
@SpringBootTest(properties = {
        "switch.issuer.timeout=400ms",
        "switch.reversal-retry-interval=200ms",
        "switch.echo-interval=1h",
        "simulator.max-latency=50ms",
        "simulator.slow-response-delay=1200ms"
})
@AutoConfigureMockMvc
class PaymentSwitchIntegrationTest {

    private static final String CARD_OK = "4761739001010010";
    private static final String CARD_DO_NOT_HONOUR = "4761739001010002";
    private static final String CARD_SLOW_ISSUER = "4761739001040009";
    private static final AtomicInteger TERMINALS = new AtomicInteger();

    @DynamicPropertySource
    static void issuerPort(DynamicPropertyRegistry registry) {
        int port = TestSocketUtils.findAvailableTcpPort();
        registry.add("simulator.port", () -> port);
        registry.add("switch.issuer.port", () -> port);
    }

    @Autowired MockMvc mvc;
    @Autowired PaymentSwitchService paymentSwitch;
    @Autowired TransactionRepository repository;
    @Autowired IssuerSimulator issuer;
    @Autowired ReconciliationService reconciliation;

    @Test
    void approvesSaleAndBankHoldsTheMoney() throws Exception {
        String terminal = newTerminal();

        mvc.perform(post("/api/v1/terminals/{tid}/sales", terminal)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sale("000001", CARD_OK, "25.50")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approved").value(true))
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.responseCode").value("00"))
                .andExpect(jsonPath("$.authCode").isString())
                .andExpect(jsonPath("$.maskedPan").value("476173******0010"))
                .andExpect(jsonPath("$.rrn").isString());

        assertThat(bankHolds(terminal)).singleElement()
                .satisfies(a -> {
                    assertThat(a.amountMinor()).isEqualTo(2550);
                    assertThat(a.status()).isEqualTo(IssuerAuthorization.Status.APPROVED);
                });
    }

    @Test
    void declinesWithIssuerResponseCode() {
        String terminal = newTerminal();

        Transaction noFunds = paymentSwitch.authorize(terminal, new Sale("000001", CARD_OK, new BigDecimal("1500.00"), "EUR")).transaction();
        Transaction refused = paymentSwitch.authorize(terminal, new Sale("000002", CARD_DO_NOT_HONOUR, new BigDecimal("10.00"), "EUR")).transaction();

        assertThat(noFunds.getStatus()).isEqualTo(TransactionStatus.DECLINED);
        assertThat(noFunds.getResponseCode()).isEqualTo("51");
        assertThat(refused.getResponseCode()).isEqualTo("05");
        assertThat(bankHolds(terminal)).isEmpty();
    }

    @Test
    void issuerTimeoutIsUnknownNotFailed_andTheReversalReleasesTheHold() {
        String terminal = newTerminal();

        Transaction tx = paymentSwitch.authorize(terminal, new Sale("000001", CARD_SLOW_ISSUER, new BigDecimal("42.00"), "EUR")).transaction();

        // The till got no answer in time: decline the sale (91), but the bank DID approve it.
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.REVERSAL_PENDING);
        assertThat(tx.getResponseCode()).isEqualTo("91");
        assertThat(bankHolds(terminal)).singleElement()
                .extracting(IssuerAuthorization::status).isEqualTo(IssuerAuthorization.Status.APPROVED);

        // The reversal job sends 0400 until the bank acknowledges it.
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            assertThat(repository.findById(tx.getId()).orElseThrow().getStatus()).isEqualTo(TransactionStatus.REVERSED);
            assertThat(bankHolds(terminal)).singleElement()
                    .extracting(IssuerAuthorization::status).isEqualTo(IssuerAuthorization.Status.REVERSED);
        });
        assertThat(reconciliation.reconcile().mismatches())
                .noneMatch(m -> m.rrn().equals(tx.getRrn()));
    }

    @Test
    void retryWithSameStanReturnsStoredResultAndDoesNotChargeTwice() throws Exception {
        String terminal = newTerminal();
        String body = sale("000777", CARD_OK, "19.99");

        String first = mvc.perform(post("/api/v1/terminals/{tid}/sales", terminal).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(false))
                .andReturn().getResponse().getContentAsString();
        String transactionId = first.replaceAll(".*\"transactionId\":\"([^\"]+)\".*", "$1");

        mvc.perform(post("/api/v1/terminals/{tid}/sales", terminal).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true))
                .andExpect(jsonPath("$.transactionId").value(transactionId));

        assertThat(bankHolds(terminal)).hasSize(1);
    }

    @Test
    void concurrentDuplicatesReachTheBankExactlyOnce() throws Exception {
        String terminal = newTerminal();
        Sale sale = new Sale("000123", CARD_OK, new BigDecimal("75.00"), "EUR");

        List<Outcome> outcomes = runConcurrently(10, i -> () -> paymentSwitch.authorize(terminal, sale));

        assertThat(outcomes).extracting(o -> o.transaction().getId()).containsOnly(outcomes.getFirst().transaction().getId());
        assertThat(outcomes).filteredOn(o -> !o.duplicate()).hasSize(1);
        assertThat(bankHolds(terminal)).hasSize(1);
    }

    @Test
    void sameStanWithDifferentAmountIsRejectedWithConflict() throws Exception {
        String terminal = newTerminal();
        mvc.perform(post("/api/v1/terminals/{tid}/sales", terminal).contentType(MediaType.APPLICATION_JSON)
                        .content(sale("000555", CARD_OK, "10.00")))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/terminals/{tid}/sales", terminal).contentType(MediaType.APPLICATION_JSON)
                        .content(sale("000555", CARD_OK, "99.00")))
                .andExpect(status().isConflict());

        assertThat(bankHolds(terminal)).hasSize(1);
    }

    @Test
    void outOfOrderResponsesOnOneSocketAreMatchedByStan() throws Exception {
        String terminal = newTerminal();

        // 40 different sales at once on the same TCP connection; the simulator answers in random order.
        List<Outcome> outcomes = runConcurrently(40, i -> () -> paymentSwitch.authorize(terminal,
                new Sale("%06d".formatted(i + 1), CARD_OK, new BigDecimal(i + 1), "EUR")));

        assertThat(outcomes).allSatisfy(o -> assertThat(o.transaction().getStatus()).isEqualTo(TransactionStatus.APPROVED));
        List<IssuerAuthorization> holds = bankHolds(terminal);
        assertThat(holds).hasSize(40);
        // Every switch record matches the bank's record with the same RRN - nobody got someone else's answer.
        for (Outcome o : outcomes) {
            Transaction tx = o.transaction();
            assertThat(holds).filteredOn(a -> a.rrn().equals(tx.getRrn())).singleElement()
                    .satisfies(a -> {
                        assertThat(a.amountMinor()).isEqualTo(tx.getAmountMinor());
                        assertThat(a.authCode()).isEqualTo(tx.getAuthCode());
                    });
        }
    }

    @Test
    void rejectsInvalidRequests() throws Exception {
        String terminal = newTerminal();
        mvc.perform(post("/api/v1/terminals/{tid}/sales", terminal).contentType(MediaType.APPLICATION_JSON)
                        .content(sale("000001", CARD_OK, "10.005")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/terminals/{tid}/sales", terminal).contentType(MediaType.APPLICATION_JSON)
                        .content(sale("000002", "4761739001010011", "10.00"))) // fails Luhn
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/terminals/{tid}/sales", "bad-tid").contentType(MediaType.APPLICATION_JSON)
                        .content(sale("000003", CARD_OK, "10.00")))
                .andExpect(status().isBadRequest());
    }

    private List<IssuerAuthorization> bankHolds(String terminal) {
        return issuer.ledger().stream().filter(a -> a.terminalId().equals(terminal)).toList();
    }

    private static <T> List<T> runConcurrently(int n, java.util.function.IntFunction<Callable<T>> task) throws Exception {
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<T>> futures = pool.invokeAll(IntStream.range(0, n).mapToObj(task).toList());
            return futures.stream().map(f -> {
                try {
                    return f.get();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }).toList();
        }
    }

    private static String newTerminal() {
        return "TERM%04d".formatted(TERMINALS.incrementAndGet());
    }

    private static String sale(String stan, String pan, String amount) {
        return """
                {"stan":"%s","pan":"%s","amount":%s,"currency":"EUR"}""".formatted(stan, pan, amount);
    }
}
