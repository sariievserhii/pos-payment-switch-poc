package dev.sariiev.posswitch.simulator;

import java.math.BigDecimal;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Behaviour of the simulated issuer (bank) host.
 *
 * @param port              TCP port the simulator listens on
 * @param maxLatency        random processing latency per request, so responses come back out of order
 * @param slowResponseDelay delay for "slow" cards (PAN ending 0009): the bank approves, but the answer arrives too late
 * @param approvalLimit     amounts above this are declined with 51 (insufficient funds)
 */
@ConfigurationProperties("simulator")
public record SimulatorProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("8583") int port,
        @DefaultValue("150ms") Duration maxLatency,
        @DefaultValue("3s") Duration slowResponseDelay,
        @DefaultValue("1000.00") BigDecimal approvalLimit) {
}
