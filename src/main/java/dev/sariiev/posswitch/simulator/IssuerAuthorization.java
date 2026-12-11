package dev.sariiev.posswitch.simulator;

import java.time.Instant;

/** What the issuer (bank) believes: an authorization hold on the cardholder's account. */
public record IssuerAuthorization(
        String rrn,
        String terminalId,
        String maskedPan,
        long amountMinor,
        String currencyCode,
        String authCode,
        Status status,
        Instant authorizedAt) {

    public enum Status { APPROVED, REVERSED }

    IssuerAuthorization reversed() {
        return new IssuerAuthorization(rrn, terminalId, maskedPan, amountMinor, currencyCode, authCode,
                Status.REVERSED, authorizedAt);
    }
}
