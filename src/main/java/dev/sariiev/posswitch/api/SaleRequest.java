package dev.sariiev.posswitch.api;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

/** What a terminal sends after the card is tapped. The STAN is the terminal's own idempotency key. */
public record SaleRequest(
        @Schema(description = "Terminal's System Trace Audit Number, its idempotency key", example = "000001")
        @NotNull @Pattern(regexp = "\\d{6}", message = "must be 6 digits") String stan,
        @Schema(description = "Card number (Luhn-checked; never stored or logged)", example = "4761739001010010")
        @NotBlank String pan,
        @Schema(description = "Amount in major units", example = "12.50")
        @NotNull @Positive @Digits(integer = 10, fraction = 2) BigDecimal amount,
        @Schema(description = "ISO 4217 alphabetic code", example = "EUR")
        @NotNull @Pattern(regexp = "[A-Z]{3}") String currency) {

    @Override
    public String toString() {
        return "SaleRequest[stan=" + stan + ", pan=<masked>, amount=" + amount + ", currency=" + currency + "]";
    }
}
