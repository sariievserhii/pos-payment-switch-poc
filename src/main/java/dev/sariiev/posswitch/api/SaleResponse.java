package dev.sariiev.posswitch.api;

import dev.sariiev.posswitch.iso.Money;
import dev.sariiev.posswitch.switching.Transaction;
import dev.sariiev.posswitch.switching.TransactionStatus;
import java.math.BigDecimal;
import java.util.UUID;

/** What the terminal prints on the receipt. */
public record SaleResponse(
        UUID transactionId,
        String terminalId,
        String stan,
        boolean approved,
        TransactionStatus status,
        String responseCode,
        String authCode,
        String rrn,
        String maskedPan,
        BigDecimal amount,
        String currency,
        boolean duplicate) {

    public static SaleResponse of(Transaction tx, boolean duplicate) {
        return new SaleResponse(tx.getId(), tx.getTerminalId(), tx.getTerminalStan(),
                tx.getStatus() == TransactionStatus.APPROVED, tx.getStatus(), tx.getResponseCode(), tx.getAuthCode(),
                tx.getRrn(), tx.getMaskedPan(), Money.fromMinorUnits(tx.getAmountMinor()), tx.getCurrency(), duplicate);
    }
}
