package dev.sariiev.posswitch.switching;

/** The terminal reused a STAN for a different card/amount: a terminal bug, never "just process it". */
public class IdempotencyConflictException extends RuntimeException {

    public IdempotencyConflictException(String terminalId, String stan) {
        super("Terminal " + terminalId + " already used STAN " + stan + " for a different request");
    }
}
