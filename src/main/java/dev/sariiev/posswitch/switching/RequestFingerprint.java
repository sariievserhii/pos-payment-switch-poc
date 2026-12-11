package dev.sariiev.posswitch.switching;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Keyed hash (HMAC-SHA256) of the request. A plain SHA-256 of a PAN can be brute-forced (the PAN space is small),
 * so the key must live in a vault/HSM in production.
 */
@Component
public class RequestFingerprint {

    private final SecretKeySpec key;

    public RequestFingerprint(SwitchProperties props) {
        this.key = new SecretKeySpec(props.fingerprintKey().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    public String of(String pan, long amountMinor, String currency) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            byte[] digest = mac.doFinal((pan + '|' + amountMinor + '|' + currency).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }
}
