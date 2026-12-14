package dev.sariiev.posswitch.iso;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/**
 * ISO 8583 carries amounts as integers in minor units (cents) and currencies as ISO 4217 numeric codes.
 */
public final class Money {

    private static final Map<String, String> NUMERIC_CURRENCY = Map.of("EUR", "978", "USD", "840", "GBP", "826");

    private Money() {
    }

    /** 12.50 -> 1250. Rejects more than 2 decimals instead of silently rounding money. */
    public static long toMinorUnits(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Amount must be positive");
        }
        try {
            return amount.setScale(2, RoundingMode.UNNECESSARY).movePointRight(2).longValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("Amount must have at most 2 decimals", e);
        }
    }

    public static BigDecimal fromMinorUnits(long minor) {
        return BigDecimal.valueOf(minor, 2);
    }

    public static String numericCurrency(String alpha) {
        String numeric = NUMERIC_CURRENCY.get(alpha);
        if (numeric == null) {
            throw new IllegalArgumentException("Unsupported currency: " + alpha);
        }
        return numeric;
    }
}
