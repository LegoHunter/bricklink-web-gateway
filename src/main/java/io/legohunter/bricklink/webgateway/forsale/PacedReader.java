package io.legohunter.bricklink.webgateway.forsale;

import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import io.legohunter.bricklink.webgateway.browser.OperationQueue;
import io.legohunter.bricklink.webgateway.browser.OperationQueue.GatewayBusyException;
import io.legohunter.bricklink.webgateway.config.GatewayProperties;
import io.legohunter.bricklink.webgateway.forsale.ForSaleExceptions.ForSaleRefusedException;
import io.legohunter.bricklink.webgateway.lot.LotExceptions.SessionUnavailableException;
import io.legohunter.bricklink.webgateway.session.SessionManager;
import io.legohunter.bricklink.webgateway.session.SessionState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Sends the paced reads: BrickLink's marketplace searches (the for-sale lots of an item, the lots a
 * store has of a wanted list), with the signed-in session.
 *
 * <p>One read at a time across every kind, each after the gate's pause, and none while the gate is
 * shut. Whether BrickLink counts the kinds together is not known, so the gateway does. The pause is
 * waited out before the read enters the browser's queue, so a lot change does not wait behind it.
 */
@Component
public class PacedReader {

    private static final Logger log = LoggerFactory.getLogger(PacedReader.class);

    private final SessionManager sessions;
    private final OperationQueue queue;
    private final ForSaleGate gate;
    private final long waitMillis;
    private final ReentrantLock oneAtATime = new ReentrantLock(true);

    public PacedReader(SessionManager sessions, OperationQueue queue, ForSaleGate gate, GatewayProperties properties) {
        this.sessions = sessions;
        this.queue = queue;
        this.gate = gate;
        this.waitMillis = properties.operationTimeout().toMillis();
    }

    /**
     * @param read the BrickLink request; it runs on the browser thread and throws
     *             {@link ForSaleRefusedException} when BrickLink refuses it
     * @throws ForSaleExceptions.ForSaleSuspendedException   while reads are off after a refusal
     * @throws ForSaleExceptions.ForSaleBudgetSpentException while the budget of the window is spent
     * @throws ForSaleRefusedException                       if BrickLink refused this read
     * @throws SessionUnavailableException                   if the session is not signed in
     * @throws GatewayBusyException                          if the reads ahead of this one took too long
     */
    public <T> T read(Supplier<T> read) {
        gate.requireOpen();
        SessionState state = sessions.snapshot().state();
        if (state != SessionState.SIGNED_IN) {
            throw new SessionUnavailableException(state);
        }
        try {
            if (!oneAtATime.tryLock(waitMillis, TimeUnit.MILLISECONDS)) {
                throw new GatewayBusyException("Too many paced reads are waiting");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GatewayBusyException("Interrupted while waiting for the paced read");
        }
        try {
            // A read ahead of this one may have been refused, or have spent the budget, while this one waited.
            gate.requireOpen();
            gate.awaitTurn();
            T result;
            try {
                result = queue.run(read);
            } catch (ForSaleRefusedException e) {
                Instant until = gate.refused(e.httpStatus());
                log.warn("BrickLink refused a paced read with HTTP {}; the paced reads are suspended until {}",
                        e.httpStatus(), until);
                throw e;
            } catch (RuntimeException e) {
                gate.failed();
                throw e;
            }
            gate.answered();
            return result;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GatewayBusyException("Interrupted while waiting for the paced read");
        } finally {
            oneAtATime.unlock();
        }
    }

    public ForSaleStatus status() {
        return gate.status();
    }
}
