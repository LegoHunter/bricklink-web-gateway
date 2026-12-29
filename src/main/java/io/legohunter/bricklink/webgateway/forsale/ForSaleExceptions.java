package io.legohunter.bricklink.webgateway.forsale;

import java.time.Duration;
import java.time.Instant;

/** What can stop a paced read besides the failures every operation shares. */
public final class ForSaleExceptions {

    private ForSaleExceptions() {
    }

    /** BrickLink refused this read. The paced reads are now suspended. Never to be taken as "no lots". */
    public static class ForSaleRefusedException extends RuntimeException {

        private final int httpStatus;

        public ForSaleRefusedException(int httpStatus) {
            super("BrickLink refused the read with HTTP " + httpStatus);
            this.httpStatus = httpStatus;
        }

        public int httpStatus() {
            return httpStatus;
        }
    }

    /** The paced reads are suspended after a refusal. BrickLink was not asked. */
    public static class ForSaleSuspendedException extends RuntimeException {

        private final Instant until;

        public ForSaleSuspendedException(Instant until) {
            super("For-sale reads are suspended until " + until + " because BrickLink refused one");
            this.until = until;
        }

        public Instant until() {
            return until;
        }
    }

    /** The budget of the window is spent. BrickLink was not asked. */
    public static class ForSaleBudgetSpentException extends RuntimeException {

        private final Instant until;

        public ForSaleBudgetSpentException(int budget, Duration window, Instant until) {
            super("The budget of " + budget + " reads in " + window.toHours() + " hours is spent; the next read may go out at "
                    + until);
            this.until = until;
        }

        public Instant until() {
            return until;
        }
    }
}
