package dev.sariiev.posswitch.switching;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("switch")
public record SwitchProperties(
        @DefaultValue("POSPOC000000001") String merchantId,
        @DefaultValue("change-me-in-a-vault") String fingerprintKey,
        @DefaultValue Issuer issuer) {

    /**
     * @param timeout how long a terminal may wait for the issuer; after that the outcome is UNKNOWN
     */
    public record Issuer(
            @DefaultValue("localhost") String host,
            @DefaultValue("8583") int port,
            @DefaultValue("1s") Duration timeout) {
    }
}
