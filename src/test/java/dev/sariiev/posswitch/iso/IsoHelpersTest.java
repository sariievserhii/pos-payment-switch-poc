package dev.sariiev.posswitch.iso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class IsoHelpersTest {

    @Test
    void masksPanKeepingFirstSixAndLastFour() {
        assertThat(Pans.mask("4761739001010010")).isEqualTo("476173******0010");
    }

    @Test
    void rejectsPanFailingLuhnCheck() {
        assertThat(Pans.passesLuhn("4761739001010010")).isTrue();
        assertThatThrownBy(() -> Pans.mask("4761739001010011")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void convertsAmountsToMinorUnitsWithoutRounding() {
        assertThat(Money.toMinorUnits(new BigDecimal("12.5"))).isEqualTo(1250);
        assertThat(Money.toMinorUnits(new BigDecimal("0.01"))).isEqualTo(1);
        assertThat(Money.fromMinorUnits(1250)).isEqualByComparingTo("12.50");
        assertThatThrownBy(() -> Money.toMinorUnits(new BigDecimal("10.005")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void mapsAlphaCurrencyToIso4217Numeric() {
        assertThat(Money.numericCurrency("EUR")).isEqualTo("978");
        assertThatThrownBy(() -> Money.numericCurrency("XYZ")).isInstanceOf(IllegalArgumentException.class);
    }
}
