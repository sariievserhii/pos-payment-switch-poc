package dev.sariiev.posswitch.api;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

/** What a terminal sends after the card is tapped. The STAN is the terminal's own idempotency key. */
public record SaleRequest(
        @NotNull @Pattern(regexp = "\\d{6}", message = "must be 6 digits") String stan,
        @NotBlank String pan,
        @NotNull @Positive @Digits(integer = 10, fraction = 2) BigDecimal amount,
        @NotNull @Pattern(regexp = "[A-Z]{3}") String currency) {

    @Override
    public String toString() {
        return "SaleRequest[stan=" + stan + ", pan=<masked>, amount=" + amount + ", currency=" + currency + "]";
    }
}
