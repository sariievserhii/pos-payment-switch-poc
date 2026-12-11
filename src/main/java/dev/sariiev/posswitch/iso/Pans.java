package dev.sariiev.posswitch.iso;

/**
 * Primary Account Number helpers. PCI DSS: the full PAN is never logged or stored, only masked (first 6 + last 4).
 */
public final class Pans {

    private Pans() {
    }

    public static String mask(String pan) {
        requireValid(pan);
        return pan.substring(0, 6) + "*".repeat(pan.length() - 10) + pan.substring(pan.length() - 4);
    }

    public static void requireValid(String pan) {
        if (pan == null || !pan.matches("\\d{13,19}") || !passesLuhn(pan)) {
            throw new IllegalArgumentException("Invalid card number");
        }
    }

    /** Luhn (mod 10) check digit validation. */
    public static boolean passesLuhn(String digits) {
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            int d = digits.charAt(digits.length() - 1 - i) - '0';
            if (i % 2 == 1) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
        }
        return sum % 10 == 0;
    }
}
