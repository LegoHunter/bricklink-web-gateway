package io.legohunter.bricklink.webgateway.forsale;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;

import io.legohunter.bricklink.webgateway.config.ForSaleProperties;
import io.legohunter.bricklink.webgateway.forsale.ForSaleExceptions.ForSaleSuspendedException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Decides when the next for-sale read may go out, and whether any may.
 *
 * <p>Two rules. Between two reads there is a pause of random length, so the reads are slow and not
 * regular. And after BrickLink refuses one, no read goes out for the suspension time: a caller that
 * keeps asking is answered here, without BrickLink seeing it.
 *
 * <p>The state is in memory. A restart clears a suspension; if BrickLink still refuses, the first
 * read afterwards sets it again.
 */
@Component
public class ForSaleGate {

    /** Waits. A test passes one that only records the time asked for. */
    @FunctionalInterface
    public interface Sleeper {
        void sleep(Duration time) throws InterruptedException;
    }

    private final ForSaleProperties properties;
    private final Clock clock;
    private final Sleeper sleeper;
    private final DoubleSupplier random;

    private long answered;
    private long refused;
    private Instant lastReadAt;
    private Integer lastHttpStatus;
    private Instant suspendedUntil;

    @Autowired
    public ForSaleGate(ForSaleProperties properties, Clock clock) {
        this(properties, clock, time -> Thread.sleep(time.toMillis()), () -> ThreadLocalRandom.current().nextDouble());
    }

    public ForSaleGate(ForSaleProperties properties, Clock clock, Sleeper sleeper, DoubleSupplier random) {
        this.properties = properties;
        this.clock = clock;
        this.sleeper = sleeper;
        this.random = random;
    }

    /** @throws ForSaleSuspendedException while reads are off after a refusal */
    public synchronized void requireOpen() {
        if (suspendedUntil != null) {
            if (clock.instant().isBefore(suspendedUntil)) {
                throw new ForSaleSuspendedException(suspendedUntil);
            }
            suspendedUntil = null;
        }
    }

    /**
     * Waits until the pause since the last read is over. The first read after a start does not wait.
     * Call it while holding the service's lock, so two callers cannot wait out the same pause.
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
        lastReadAt = clock.instant();
        lastHttpStatus = 200;
    }

    /** Records a refusal and switches reads off for the suspension time. */
    public synchronized Instant refused(int httpStatus) {
        refused++;
        lastReadAt = clock.instant();
        lastHttpStatus = httpStatus;
        suspendedUntil = lastReadAt.plus(properties.suspension());
        return suspendedUntil;
    }

    /** A read that ended some other way (an unexpected page, a browser failure) still counts for the pause. */
    public synchronized void failed() {
        lastReadAt = clock.instant();
        lastHttpStatus = null;
    }

    public synchronized ForSaleStatus status() {
        Instant until = suspendedUntil != null && clock.instant().isBefore(suspendedUntil) ? suspendedUntil : null;
        return new ForSaleStatus(answered, refused, lastReadAt, lastHttpStatus, until,
                properties.minGap().toMillis() / 1000.0, properties.maxGap().toMillis() / 1000.0);
    }
}
