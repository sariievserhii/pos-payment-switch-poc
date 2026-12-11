package dev.sariiev.posswitch.switching;

import static dev.sariiev.posswitch.iso.IsoSpec.*;

import dev.sariiev.posswitch.iso.IsoSpec;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import org.jpos.iso.ISOException;
import org.jpos.iso.ISOMsg;
import org.jpos.iso.channel.ASCIIChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

/**
 * One persistent TCP connection to the issuer, shared by all requests - the way bank links usually work.
 *
 * <p>Many threads send on the same socket; a single reader thread receives responses, which can arrive in
 * any order. Each response is matched to its waiting caller by STAN (field 11). A response that arrives
 * after its caller gave up is "late" and is ignored - the reversal job settles that transaction.
 */
@Component
public class IssuerConnection implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(IssuerConnection.class);
    private static final int MAX_STAN = 999_999;

    private final SwitchProperties.Issuer props;
    private final Map<String, CompletableFuture<ISOMsg>> inFlight = new ConcurrentHashMap<>();
    private final AtomicInteger stanSequence = new AtomicInteger();
    private final ReentrantLock connectLock = new ReentrantLock();
    private final ReentrantLock sendLock = new ReentrantLock();
    private volatile ASCIIChannel channel;
    private volatile boolean closed;

    public IssuerConnection(SwitchProperties props) {
        this.props = props.issuer();
    }

    /** System Trace Audit Number for the switch-to-issuer leg: 000001..999999, then wraps. */
    public String nextStan() {
        return "%06d".formatted(Math.floorMod(stanSequence.getAndIncrement(), MAX_STAN) + 1);
    }

    /**
     * Sends a request and blocks (cheaply, on a virtual thread) until the matching response or the timeout.
     *
     * @throws IssuerUnavailableException the outcome at the issuer is unknown
     */
    public ISOMsg send(ISOMsg request) {
        String stan = request.getString(STAN);
        CompletableFuture<ISOMsg> response = new CompletableFuture<>();
        if (inFlight.putIfAbsent(stan, response) != null) {
            throw new IllegalStateException("STAN " + stan + " is already in flight");
        }
        try {
            ASCIIChannel ch = connected();
            sendLock.lock();
            try {
                ch.send(request);
            } finally {
                sendLock.unlock();
            }
            return response.get(props.timeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new IssuerUnavailableException("No response for STAN " + stan + " within " + props.timeout(), e);
        } catch (ExecutionException e) {
            throw new IssuerUnavailableException("Connection lost while waiting for STAN " + stan, e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IssuerUnavailableException("Interrupted while waiting for STAN " + stan, e);
        } catch (IOException | ISOException e) {
            throw new IssuerUnavailableException("Could not send STAN " + stan, e);
        } finally {
            inFlight.remove(stan, response);
        }
    }

    private ASCIIChannel connected() throws IOException {
        ASCIIChannel current = channel;
        if (current != null && current.isConnected()) {
            return current;
        }
        connectLock.lock();
        try {
            if (channel != null && channel.isConnected()) {
                return channel;
            }
            if (closed) {
                throw new IOException("Issuer connection is closed");
            }
            ASCIIChannel fresh = new ASCIIChannel(props.host(), props.port(), IsoSpec.packager());
            fresh.connect();
            channel = fresh;
            Thread.ofVirtual().name("issuer-reader").start(() -> readLoop(fresh));
            log.info("Connected to issuer {}:{}", props.host(), props.port());
            return fresh;
        } finally {
            connectLock.unlock();
        }
    }

    private void readLoop(ASCIIChannel ch) {
        try {
            while (!closed && ch.isConnected()) {
                ISOMsg response = ch.receive();
                CompletableFuture<ISOMsg> waiting = inFlight.remove(response.getString(STAN));
                if (waiting != null) {
                    waiting.complete(response);
                } else {
                    log.warn("Late response {} STAN={} RRN={} RC={} - caller already timed out, ignored",
                            response.getMTI(), response.getString(STAN), response.getString(RRN),
                            response.getString(RESPONSE_CODE));
                }
            }
        } catch (IOException | ISOException e) {
            if (!closed) {
                log.warn("Issuer connection lost: {}", e.toString());
            }
        } finally {
            try {
                ch.disconnect();
            } catch (IOException ignored) {
                // already closed
            }
            if (channel == ch) {
                // Fail fast instead of letting callers wait for the full timeout; outcome stays unknown.
                inFlight.values().forEach(f -> f.completeExceptionally(new IOException("Issuer connection lost")));
            }
        }
    }

    @Override
    public void destroy() throws IOException {
        closed = true;
        ASCIIChannel ch = channel;
        if (ch != null) {
            ch.disconnect();
        }
    }
}
