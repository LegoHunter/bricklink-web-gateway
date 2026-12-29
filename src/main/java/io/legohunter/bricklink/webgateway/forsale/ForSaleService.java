package io.legohunter.bricklink.webgateway.forsale;

import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

import io.legohunter.bricklink.webgateway.browser.OperationQueue;
import io.legohunter.bricklink.webgateway.browser.OperationQueue.GatewayBusyException;
import io.legohunter.bricklink.webgateway.config.GatewayProperties;
import io.legohunter.bricklink.webgateway.forsale.ForSaleClient.Page;
import io.legohunter.bricklink.webgateway.forsale.ForSaleExceptions.ForSaleRefusedException;
import io.legohunter.bricklink.webgateway.lot.LotExceptions.SessionUnavailableException;
import io.legohunter.bricklink.webgateway.session.SessionManager;
import io.legohunter.bricklink.webgateway.session.SessionState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Reads the for-sale lots of a catalog item with the signed-in session, one page at a time.
 *
 * <p>One read at a time, each after the gate's pause, and none while the gate is shut. The pause is
 * waited out before the read enters the browser's queue, so a lot change does not wait behind it.
 * The read changes nothing on BrickLink, so the stockroom guard does not apply.
 */
@Service
public class ForSaleService {

    private static final Logger log = LoggerFactory.getLogger(ForSaleService.class);

    private final SessionManager sessions;
    private final OperationQueue queue;
    private final ForSaleClient client;
    private final ForSaleGate gate;
    private final long waitMillis;
    private final ReentrantLock oneAtATime = new ReentrantLock(true);

    public ForSaleService(SessionManager sessions, OperationQueue queue, ForSaleClient client, ForSaleGate gate,
                          GatewayProperties properties) {
        this.sessions = sessions;
        this.queue = queue;
        this.client = client;
        this.gate = gate;
        this.waitMillis = properties.operationTimeout().toMillis();
    }

    /**
     * @return BrickLink's answer as it sent it
     * @throws ForSaleExceptions.ForSaleSuspendedException while reads are off after a refusal
     * @throws ForSaleRefusedException                     if BrickLink refused this read
     * @throws GatewayBusyException                        if the reads ahead of this one took too long
     */
    public String page(long itemId, int colorId, String condition, String shipsTo, int page) {
        gate.requireOpen();
        SessionState state = sessions.snapshot().state();
        if (state != SessionState.SIGNED_IN) {
            throw new SessionUnavailableException(state);
        }
        try {
            if (!oneAtATime.tryLock(waitMillis, TimeUnit.MILLISECONDS)) {
                throw new GatewayBusyException("Too many for-sale reads are waiting");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GatewayBusyException("Interrupted while waiting for the for-sale read");
        }
        try {
            // A read ahead of this one may have been refused while this one waited.
            gate.requireOpen();
            gate.awaitTurn();
            Page result;
            try {
                result = queue.run(() -> client.page(itemId, colorId, condition, shipsTo, page));
            } catch (ForSaleRefusedException e) {
                Instant until = gate.refused(e.httpStatus());
                log.warn("BrickLink refused a for-sale read with HTTP {}; for-sale reads are suspended until {}",
                        e.httpStatus(), until);
                throw e;
            } catch (RuntimeException e) {
                gate.failed();
                throw e;
            }
            gate.answered();
            log.info("For-sale lots of item {} colour {} condition {} page {} read ({} of {} lots)", itemId, colorId,
                    condition.isEmpty() ? "any" : condition, page, result.lots(), result.totalCount());
            return result.json();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GatewayBusyException("Interrupted while waiting for the for-sale read");
        } finally {
            oneAtATime.unlock();
        }
    }

    public ForSaleStatus status() {
        return gate.status();
    }
}
