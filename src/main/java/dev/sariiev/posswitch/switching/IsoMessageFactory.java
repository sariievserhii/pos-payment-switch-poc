package dev.sariiev.posswitch.switching;

import static dev.sariiev.posswitch.iso.IsoSpec.*;

import dev.sariiev.posswitch.iso.Money;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import org.jpos.iso.ISOMsg;
import org.springframework.stereotype.Component;

/** Builds the ISO 8583 messages the switch sends to the issuer. */
@Component
public class IsoMessageFactory {

    private static final DateTimeFormatter TRANSMISSION = DateTimeFormatter.ofPattern("MMddHHmmss").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter LOCAL_TIME_FMT = DateTimeFormatter.ofPattern("HHmmss").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter LOCAL_DATE_FMT = DateTimeFormatter.ofPattern("MMdd").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter RRN_PREFIX = DateTimeFormatter.ofPattern("yDDDHH").withZone(ZoneOffset.UTC);

    private final Clock clock;
    private final String merchantId;

    public IsoMessageFactory(Clock clock, SwitchProperties props) {
        this.clock = clock;
        this.merchantId = props.merchantId();
    }

    public String transmissionDateTime() {
        return TRANSMISSION.format(clock.instant());
    }

    /** Retrieval Reference Number: 12 chars, Y + day-of-year + hour + STAN - unique for the transaction's life. */
    public String rrn(String hostStan) {
        String prefix = RRN_PREFIX.format(clock.instant());
        return prefix.substring(prefix.length() - 6) + hostStan;
    }

    /** 0200: authorize and capture a purchase. The clear PAN only exists in memory, on its way to the bank. */
    public ISOMsg financialRequest(Transaction tx, String clearPan) {
        ISOMsg msg = new ISOMsg(MTI_FINANCIAL_REQUEST);
        msg.set(PAN, clearPan);
        msg.set(PROCESSING_CODE, PROCESSING_CODE_PURCHASE);
        msg.set(AMOUNT, Long.toString(tx.getAmountMinor()));
        msg.set(TRANSMISSION_DATE_TIME, tx.getTransmissionDateTime());
        msg.set(STAN, tx.getHostStan());
        msg.set(LOCAL_TIME, LOCAL_TIME_FMT.format(tx.getCreatedAt()));
        msg.set(LOCAL_DATE, LOCAL_DATE_FMT.format(tx.getCreatedAt()));
        msg.set(POS_ENTRY_MODE, POS_ENTRY_CONTACTLESS_CHIP);
        msg.set(RRN, tx.getRrn());
        msg.set(TERMINAL_ID, tx.getTerminalId());
        msg.set(MERCHANT_ID, merchantId);
        msg.set(CURRENCY_CODE, Money.numericCurrency(tx.getCurrency()));
        return msg;
    }

    /**
     * 0400: undo a transaction whose outcome is unknown. It needs no PAN (which we don't keep): the issuer finds
     * the original by RRN and by field 90 (original MTI + STAN + transmission time + institution ids).
     * Every message gets its own new STAN; the RRN stays the same.
     */
    public ISOMsg reversalRequest(Transaction tx, String newHostStan) {
        ISOMsg msg = new ISOMsg(MTI_REVERSAL_REQUEST);
        msg.set(PROCESSING_CODE, PROCESSING_CODE_PURCHASE);
        msg.set(AMOUNT, Long.toString(tx.getAmountMinor()));
        msg.set(TRANSMISSION_DATE_TIME, transmissionDateTime());
        msg.set(STAN, newHostStan);
        msg.set(RRN, tx.getRrn());
        msg.set(TERMINAL_ID, tx.getTerminalId());
        msg.set(MERCHANT_ID, merchantId);
        msg.set(CURRENCY_CODE, Money.numericCurrency(tx.getCurrency()));
        msg.set(ORIGINAL_DATA_ELEMENTS, MTI_FINANCIAL_REQUEST + tx.getHostStan() + tx.getTransmissionDateTime()
                + "0".repeat(11) + "0".repeat(11));
        return msg;
    }

    /** 0800 echo test: keeps the link alive and proves the issuer is reachable. */
    public ISOMsg echoRequest(String hostStan) {
        ISOMsg msg = new ISOMsg(MTI_NETWORK_REQUEST);
        msg.set(TRANSMISSION_DATE_TIME, transmissionDateTime());
        msg.set(STAN, hostStan);
        msg.set(NETWORK_MANAGEMENT_CODE, NETWORK_ECHO_TEST);
        return msg;
    }
}
