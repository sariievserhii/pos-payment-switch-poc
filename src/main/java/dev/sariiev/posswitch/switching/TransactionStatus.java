package dev.sariiev.posswitch.switching;

public enum TransactionStatus {
    /** Saved before calling the issuer; the call is in progress. */
    PENDING,
    APPROVED,
    DECLINED,
    /**
     * No answer from the issuer: the outcome is UNKNOWN (never treat it as FAILED - the bank may have approved).
     * The terminal declines the sale and the reversal job releases any hold at the bank.
     */
    REVERSAL_PENDING,
    /** The issuer acknowledged the reversal: no money is held. */
    REVERSED
}
