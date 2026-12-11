package dev.sariiev.posswitch.switching;

import static dev.sariiev.posswitch.iso.IsoSpec.RESPONSE_CODE;

import org.jpos.iso.ISOMsg;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 0800/0810 network echo: detects a dead bank link before a cardholder does. */
@Component
public class EchoJob {

    private static final Logger log = LoggerFactory.getLogger(EchoJob.class);

    private final IssuerConnection issuer;
    private final IsoMessageFactory messages;

    public EchoJob(IssuerConnection issuer, IsoMessageFactory messages) {
        this.issuer = issuer;
        this.messages = messages;
    }

    @Scheduled(initialDelayString = "${switch.echo-interval:30s}", fixedDelayString = "${switch.echo-interval:30s}")
    public void echo() {
        try {
            ISOMsg response = issuer.send(messages.echoRequest(issuer.nextStan()));
            log.debug("Echo OK ({})", response.getString(RESPONSE_CODE));
        } catch (IssuerUnavailableException e) {
            log.warn("Echo test failed: {}", e.getMessage());
        }
    }
}
