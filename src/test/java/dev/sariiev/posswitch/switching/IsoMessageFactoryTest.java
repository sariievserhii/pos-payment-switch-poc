package dev.sariiev.posswitch.switching;

import static dev.sariiev.posswitch.iso.IsoSpec.*;
import static org.assertj.core.api.Assertions.assertThat;

import dev.sariiev.posswitch.iso.IsoSpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.jpos.iso.ISOException;
import org.jpos.iso.ISOMsg;
import org.junit.jupiter.api.Test;

class IsoMessageFactoryTest {

    private static final Instant NOW = Instant.parse("2026-12-11T09:30:15Z");

    private final IsoMessageFactory factory = new IsoMessageFactory(Clock.fixed(NOW, ZoneOffset.UTC),
            new SwitchProperties("POSPOC000000001", new SwitchProperties.Issuer("localhost", 8583, Duration.ofSeconds(1)),
                    Duration.ofSeconds(2), Duration.ofSeconds(30)));

    private final Transaction tx = Transaction.pending("TERM0001", "000042", "476173******0010", 2550, "EUR",
            "000007", factory.rrn("000007"), factory.transmissionDateTime(), NOW);

    @Test
    void rrnIsYearDigitDayOfYearHourAndStan() {
        // 2026 -> 6, 11 December -> day 345, 09h, STAN 000007
        assertThat(factory.rrn("000007")).isEqualTo("634509000007").hasSize(12);
    }

    @Test
    void financialRequestSurvivesPackAndUnpack() throws ISOException {
        ISOMsg request = factory.financialRequest(tx, "4761739001010010");

        byte[] wire = pack(request);
        ISOMsg parsed = unpack(wire);

        assertThat(new String(wire, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("0200");
        assertThat(parsed.getMTI()).isEqualTo(MTI_FINANCIAL_REQUEST);
        assertThat(parsed.getString(PAN)).isEqualTo("4761739001010010");
        assertThat(parsed.getString(AMOUNT)).isEqualTo("000000002550"); // n12, minor units
        assertThat(parsed.getString(TRANSMISSION_DATE_TIME)).isEqualTo("1211093015");
        assertThat(parsed.getString(STAN)).isEqualTo("000007");
        assertThat(parsed.getString(RRN)).isEqualTo("634509000007");
        assertThat(parsed.getString(TERMINAL_ID)).isEqualTo("TERM0001");
        assertThat(parsed.getString(CURRENCY_CODE)).isEqualTo("978");
    }

    @Test
    void reversalCarriesNoPanButReferencesTheOriginal() throws ISOException {
        ISOMsg reversal = unpack(pack(factory.reversalRequest(tx, "000008")));

        assertThat(reversal.getMTI()).isEqualTo(MTI_REVERSAL_REQUEST);
        assertThat(reversal.hasField(PAN)).isFalse();
        assertThat(reversal.getString(STAN)).isEqualTo("000008");       // a new STAN for the new message
        assertThat(reversal.getString(RRN)).isEqualTo(tx.getRrn());     // the same RRN as the original
        assertThat(reversal.getString(ORIGINAL_DATA_ELEMENTS))
                .hasSize(42)
                .startsWith("0200" + "000007" + "1211093015");
    }

    private static byte[] pack(ISOMsg msg) throws ISOException {
        msg.setPackager(IsoSpec.packager());
        return msg.pack();
    }

    private static ISOMsg unpack(byte[] wire) throws ISOException {
        ISOMsg msg = new ISOMsg();
        msg.setPackager(IsoSpec.packager());
        msg.unpack(wire);
        return msg;
    }
}
