package dev.sariiev.posswitch.switching;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param reversalRetryInterval how often {@link ReversalJob} runs (read by its {@code @Scheduled} placeholder)
 * @param pendingRecoveryAfter  a sale still PENDING after this is abandoned and gets reversed; must exceed the issuer timeout
 */
@ConfigurationProperties("switch")
public record SwitchProperties(
        @DefaultValue("POSPOC000000001") String merchantId,
        @DefaultValue Issuer issuer,
        @DefaultValue("2s") Duration reversalRetryInterval,
        @DefaultValue("30s") Duration pendingRecoveryAfter) {

    /**
     * @param timeout how long a terminal may wait for the issuer; after that the outcome is UNKNOWN
     */
    public record Issuer(
            @DefaultValue("localhost") String host,
            @DefaultValue("8583") int port,
            @DefaultValue("1s") Duration timeout) {
    }
}
