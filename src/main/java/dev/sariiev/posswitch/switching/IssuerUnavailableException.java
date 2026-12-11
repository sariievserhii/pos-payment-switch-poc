package dev.sariiev.posswitch.switching;

/**
 * No answer from the issuer: timeout, send failure or lost connection.
 * The outcome at the bank is UNKNOWN - the request may or may not have been approved.
 */
public class IssuerUnavailableException extends RuntimeException {

    public IssuerUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
