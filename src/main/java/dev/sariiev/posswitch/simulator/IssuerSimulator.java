package dev.sariiev.posswitch.simulator;

import static dev.sariiev.posswitch.iso.IsoSpec.*;

import dev.sariiev.posswitch.iso.Money;
import dev.sariiev.posswitch.iso.Pans;
import java.io.IOException;
import java.net.ServerSocket;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.ReentrantLock;
import org.jpos.iso.ISOException;
import org.jpos.iso.ISOMsg;
import org.jpos.iso.channel.ASCIIChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * A fake issuer (bank) host speaking ISO 8583 over TCP, so the switch can be demoed and tested end to end.
 *
 * <p>Test cards (all pass the Luhn check):
 * <ul>
 *   <li>PAN ending 0002 - declined 05 (do not honour)</li>
 *   <li>PAN ending 0009 - approved, but the response arrives after the switch's timeout</li>
 *   <li>amount above the approval limit - declined 51 (insufficient funds)</li>
 *   <li>anything else - approved 00</li>
 * </ul>
 * Each request is processed on its own virtual thread with random latency, so responses on the single
 * connection come back <b>out of order</b> - the switch must match them by STAN.
 */
@Component
@ConditionalOnBooleanProperty("simulator.enabled")
public class IssuerSimulator implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(IssuerSimulator.class);
    private static final String AUTH_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ0123456789";

    private final SimulatorProperties props;
    private final long approvalLimitMinor;
    private final Map<String, IssuerAuthorization> ledgerByRrn = new ConcurrentHashMap<>();
    private final Set<ASCIIChannel> clients = ConcurrentHashMap.newKeySet();
    private final SecureRandom random = new SecureRandom();
    private ExecutorService workers;
    private volatile ServerSocket serverSocket;
    private volatile boolean running;

    public IssuerSimulator(SimulatorProperties props) {
        this.props = props;
        this.approvalLimitMinor = Money.toMinorUnits(props.approvalLimit());
    }

    @Override
    public void start() {
        try {
            serverSocket = new ServerSocket(props.port());
        } catch (IOException e) {
            throw new IllegalStateException("Issuer simulator cannot listen on port " + props.port(), e);
        }
        workers = Executors.newVirtualThreadPerTaskExecutor();
        running = true;
        Thread.ofVirtual().name("issuer-sim-acceptor").start(this::acceptLoop);
        log.info("Issuer simulator listening on port {}", props.port());
    }

    private void acceptLoop() {
        while (running) {
            try {
                ASCIIChannel channel = new ASCIIChannel(packager());
                channel.accept(serverSocket);
                clients.add(channel);
                Thread.ofVirtual().name("issuer-sim-session").start(() -> serve(channel));
            } catch (IOException e) {
                if (running) {
                    log.warn("Accept failed: {}", e.toString());
                }
            }
        }
    }

    private void serve(ASCIIChannel channel) {
        ReentrantLock writeLock = new ReentrantLock(); // many workers answer on one socket
        try {
            while (running && channel.isConnected()) {
                ISOMsg request = channel.receive();
                workers.submit(() -> respond(channel, writeLock, request));
            }
        } catch (IOException | ISOException e) {
            if (running) {
                log.info("Switch disconnected: {}", e.toString());
            }
        } finally {
            clients.remove(channel);
            disconnectQuietly(channel);
        }
    }

    private void respond(ASCIIChannel channel, ReentrantLock writeLock, ISOMsg request) {
        try {
            ISOMsg response = switch (request.getMTI()) {
                case MTI_FINANCIAL_REQUEST -> authorize(request);
                case MTI_REVERSAL_REQUEST -> reverse(request);
                case MTI_NETWORK_REQUEST -> echo(request);
                default -> answer(request, "12"); // invalid transaction
            };
            writeLock.lock();
            try {
                channel.send(response);
            } finally {
                writeLock.unlock();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | ISOException e) {
            log.warn("Could not answer STAN {}: {}", request.getString(STAN), e.toString());
        }
    }

    private ISOMsg authorize(ISOMsg request) throws ISOException, InterruptedException {
        String pan = request.getString(PAN);
        long amountMinor = Long.parseLong(request.getString(AMOUNT));
        String rrn = request.getString(RRN);

        String responseCode;
        if (pan.endsWith("0002")) {
            responseCode = RC_DO_NOT_HONOUR;
        } else if (amountMinor > approvalLimitMinor) {
            responseCode = RC_INSUFFICIENT_FUNDS;
        } else {
            responseCode = RC_APPROVED;
        }

        ISOMsg response = answer(request, responseCode);
        if (RC_APPROVED.equals(responseCode)) {
            String authCode = authCode();
            response.set(AUTH_CODE, authCode);
            // The hold is placed NOW - even if the response never reaches the terminal.
            ledgerByRrn.put(rrn, new IssuerAuthorization(rrn, request.getString(TERMINAL_ID).trim(), Pans.mask(pan),
                    amountMinor, request.getString(CURRENCY_CODE), authCode, IssuerAuthorization.Status.APPROVED,
                    Instant.now()));
        }

        Duration delay = pan.endsWith("0009")
                ? props.slowResponseDelay()
                : Duration.ofMillis(ThreadLocalRandom.current().nextLong(props.maxLatency().toMillis() + 1));
        Thread.sleep(delay);
        return response;
    }

    /** Reversals are idempotent: reversing twice, or reversing something never seen, still answers 00. */
    private ISOMsg reverse(ISOMsg request) throws ISOException {
        IssuerAuthorization reversed = ledgerByRrn.computeIfPresent(request.getString(RRN), (rrn, auth) -> auth.reversed());
        log.info("Reversal for RRN {}: {}", request.getString(RRN), reversed == null ? "nothing to reverse" : "hold released");
        return answer(request, RC_APPROVED);
    }

    private ISOMsg echo(ISOMsg request) throws ISOException {
        return answer(request, RC_APPROVED);
    }

    private ISOMsg answer(ISOMsg request, String responseCode) throws ISOException {
        ISOMsg response = (ISOMsg) request.clone();
        response.setResponseMTI();
        response.unset(PAN); // never echo the card number back
        response.set(RESPONSE_CODE, responseCode);
        return response;
    }

    private String authCode() {
        StringBuilder code = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            code.append(AUTH_CODE_ALPHABET.charAt(random.nextInt(AUTH_CODE_ALPHABET.length())));
        }
        return code.toString();
    }

    public List<IssuerAuthorization> ledger() {
        return ledgerByRrn.values().stream()
                .sorted(Comparator.comparing(IssuerAuthorization::authorizedAt))
                .toList();
    }

    @Override
    public void stop() {
        running = false;
        try {
            if (serverSocket != null) {
                serverSocket.close();
            }
        } catch (IOException ignored) {
            // shutting down
        }
        clients.forEach(IssuerSimulator::disconnectQuietly);
        if (workers != null) {
            workers.shutdownNow();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private static void disconnectQuietly(ASCIIChannel channel) {
        try {
            channel.disconnect();
        } catch (IOException ignored) {
            // already closed
        }
    }
}
