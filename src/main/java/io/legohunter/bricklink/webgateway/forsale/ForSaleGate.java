package io.legohunter.bricklink.webgateway.forsale;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;

import io.legohunter.bricklink.webgateway.config.ForSaleProperties;
import io.legohunter.bricklink.webgateway.forsale.ForSaleExceptions.ForSaleBudgetSpentException;
import io.legohunter.bricklink.webgateway.forsale.ForSaleExceptions.ForSaleSuspendedException;
import io.legohunter.bricklink.webgateway.forsale.ForSaleStateStore.State;
import io.legohunter.bricklink.webgateway.forsale.ForSaleStateStore.UnreadableStateException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Decides when the next paced read may go out, and whether any may.
 *
 * <p>Three rules. Between two reads there is a pause of random length, so the reads are slow and not
 * regular. Within one budget window only so many reads go out, so that BrickLink has no reason to
 * refuse. And after BrickLink refuses one all the same, no read goes out for the suspension time. A
 * caller that keeps asking is answered here, without BrickLink seeing it.
 *
 * <p>The suspension and the reads of the window are kept in the state file, so a restart does not
 * open the gate. If that file cannot be read the gate starts suspended: what it forgot may have been
 * a suspension.
 */
@Component
public class ForSaleGate {

    private static final Logger log = LoggerFactory.getLogger(ForSaleGate.class);

    /** Waits. A test passes one that only records the time asked for. */
    @FunctionalInterface
    public interface Sleeper {
        void sleep(Duration time) throws InterruptedException;
    }

    private final ForSaleProperties properties;
    private final Clock clock;
    private final ForSaleStateStore store;
    private final Sleeper sleeper;
    private final DoubleSupplier random;

    /** When each read of the budget window was sent, oldest first. */
    private final Deque<Instant> sent = new ArrayDeque<>();
    private long answered;
    private long refused;
    private Instant lastReadAt;
    private Integer lastHttpStatus;
    private Instant suspendedUntil;

    @Autowired
    public ForSaleGate(ForSaleProperties properties, Clock clock, ForSaleStateStore store) {
        this(properties, clock, store, time -> Thread.sleep(time.toMillis()),
                () -> ThreadLocalRandom.current().nextDouble());
    }

    public ForSaleGate(ForSaleProperties properties, Clock clock, ForSaleStateStore store, Sleeper sleeper,
                       DoubleSupplier random) {
        this.properties = properties;
        this.clock = clock;
        this.store = store;
        this.sleeper = sleeper;
        this.random = random;
        try {
            State kept = store.load();
            suspendedUntil = kept.suspendedUntil();
            sent.addAll(kept.sent());
            lastReadAt = sent.peekLast();
        } catch (UnreadableStateException e) {
            suspendedUntil = clock.instant().plus(properties.suspension());
            log.warn("{}. The paced reads start suspended until {}", e.getMessage(), suspendedUntil);
            keep();
        }
    }

    /**
     * @throws ForSaleSuspendedException   while reads are off after a refusal
     * @throws ForSaleBudgetSpentException while the budget of the window is spent
     */
    public synchronized void requireOpen() {
        Instant now = clock.instant();
        if (suspendedUntil != null) {
            if (now.isBefore(suspendedUntil)) {
                throw new ForSaleSuspendedException(suspendedUntil);
            }
            suspendedUntil = null;
        }
        Instant spentUntil = budgetSpentUntil(now);
        if (spentUntil != null) {
            throw new ForSaleBudgetSpentException(properties.budget(), properties.budgetWindow(), spentUntil);
        }
    }

    /**
     * Waits until the pause since the last read is over. The first read does not wait.
     * Call it while holding the reader's lock, so two callers cannot wait out the same pause.
     */
    public void awaitTurn() throws InterruptedException {
        Duration wait;
        synchronized (this) {
            if (lastReadAt == null) {
                return;
            }
            long span = properties.maxGap().minus(properties.minGap()).toMillis();
            Duration gap = properties.minGap().plusMillis(Math.round(span * random.getAsDouble()));
            wait = gap.minus(Duration.between(lastReadAt, clock.instant()));
        }
        if (wait.isPositive()) {
            sleeper.sleep(wait);
        }
    }

    public synchronized void answered() {
        answered++;
        lastHttpStatus = 200;
        count();
    }

    /** Records a refusal and switches reads off for the suspension time. */
    public synchronized Instant refused(int httpStatus) {
        refused++;
        lastHttpStatus = httpStatus;
        suspendedUntil = clock.instant().plus(properties.suspension());
        count();
        return suspendedUntil;
    }

    /**
     * A read that ended some other way (an unexpected page, a browser failure) still counts for the
     * pause and for the budget: BrickLink may have seen it.
     */
    public synchronized void failed() {
        lastHttpStatus = null;
        count();
    }

    public synchronized ForSaleStatus status() {
        Instant now = clock.instant();
        Instant until = suspendedUntil != null && now.isBefore(suspendedUntil) ? suspendedUntil : null;
        Instant spentUntil = budgetSpentUntil(now);
        return new ForSaleStatus(answered, refused, lastReadAt, lastHttpStatus, until,
                properties.minGap().toMillis() / 1000.0, properties.maxGap().toMillis() / 1000.0, properties.budget(),
                properties.budgetWindow().toMinutes() / 60.0, sent.size(), spentUntil);
    }

    /** Drops the reads that have left the window. @return when the oldest one leaves it, if the budget is spent */
    private Instant budgetSpentUntil(Instant now) {
        Instant windowStart = now.minus(properties.budgetWindow());
        while (!sent.isEmpty() && !sent.peekFirst().isAfter(windowStart)) {
            sent.removeFirst();
        }
        return sent.size() >= properties.budget() ? sent.peekFirst().plus(properties.budgetWindow()) : null;
    }

    private void count() {
        lastReadAt = clock.instant();
        sent.addLast(lastReadAt);
        keep();
    }

    private void keep() {
        store.save(new State(suspendedUntil, List.copyOf(sent)));
    }
}
