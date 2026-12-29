package io.legohunter.bricklink.webgateway.forsale;

import java.time.Instant;

/**
 * The for-sale reads since the gateway started.
 *
 * @param readsAnswered  reads BrickLink answered with a for-sale list
 * @param readsRefused   reads BrickLink refused
 * @param lastReadAt     when the last read finished, or null
 * @param lastHttpStatus what BrickLink answered to the last read, or null
 * @param suspendedUntil until when reads are off after a refusal, or null when they are on
 * @param minGapSeconds  shortest pause between two reads
 * @param maxGapSeconds  longest pause between two reads
 */
public record ForSaleStatus(long readsAnswered, long readsRefused, Instant lastReadAt, Integer lastHttpStatus,
                            Instant suspendedUntil, double minGapSeconds, double maxGapSeconds) {
}
