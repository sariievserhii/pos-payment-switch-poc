package dev.sariiev.posswitch.iso;

import org.jpos.iso.ISOPackager;
import org.jpos.iso.packager.ISO87APackager;

/**
 * The subset of ISO 8583:1987 this PoC uses: message types (MTI), data elements and response codes.
 */
public final class IsoSpec {

    // Message type indicators: version 0, class (2 = financial, 4 = reversal, 8 = network), function, origin
    public static final String MTI_FINANCIAL_REQUEST = "0200";
    public static final String MTI_FINANCIAL_RESPONSE = "0210";
    public static final String MTI_REVERSAL_REQUEST = "0400";
    public static final String MTI_REVERSAL_RESPONSE = "0410";
    public static final String MTI_NETWORK_REQUEST = "0800";
    public static final String MTI_NETWORK_RESPONSE = "0810";

    // Data elements
    public static final int PAN = 2;
    public static final int PROCESSING_CODE = 3;
    public static final int AMOUNT = 4;
    public static final int TRANSMISSION_DATE_TIME = 7;
    public static final int STAN = 11;
    public static final int LOCAL_TIME = 12;
    public static final int LOCAL_DATE = 13;
    public static final int POS_ENTRY_MODE = 22;
    public static final int RRN = 37;
    public static final int AUTH_CODE = 38;
    public static final int RESPONSE_CODE = 39;
    public static final int TERMINAL_ID = 41;
    public static final int MERCHANT_ID = 42;
    public static final int CURRENCY_CODE = 49;
    public static final int NETWORK_MANAGEMENT_CODE = 70;
    public static final int ORIGINAL_DATA_ELEMENTS = 90;

    // Field values
    public static final String PROCESSING_CODE_PURCHASE = "000000";
    public static final String POS_ENTRY_CONTACTLESS_CHIP = "071";
    public static final String NETWORK_ECHO_TEST = "301";

    // Response codes (field 39)
    public static final String RC_APPROVED = "00";
    public static final String RC_DO_NOT_HONOUR = "05";
    public static final String RC_INSUFFICIENT_FUNDS = "51";
    public static final String RC_ISSUER_UNAVAILABLE = "91";

    private IsoSpec() {
    }

    /** ASCII ISO 8583:1987 packager: bitmap + fields encoded as ASCII characters. */
    public static ISOPackager packager() {
        return new ISO87APackager();
    }
}
