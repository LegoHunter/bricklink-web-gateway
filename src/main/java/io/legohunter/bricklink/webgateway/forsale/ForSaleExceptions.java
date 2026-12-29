package io.legohunter.bricklink.webgateway.forsale;

import java.time.Instant;

/** What can stop a for-sale read besides the failures every operation shares. */
public final class ForSaleExceptions {

    private ForSaleExceptions() {
    }

    /** BrickLink refused this read. For-sale reads are now suspended. Never to be taken as "no lots". */
    public static class ForSaleRefusedException extends RuntimeException {

        private final int httpStatus;

        public ForSaleRefusedException(int httpStatus) {
            super("BrickLink refused the for-sale read with HTTP " + httpStatus);
            this.httpStatus = httpStatus;
        }

        public int httpStatus() {
            return httpStatus;
        }
    }

    /** For-sale reads are suspended after a refusal. BrickLink was not asked. */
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
}
