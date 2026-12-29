package io.legohunter.bricklink.webgateway.forsale;

import java.time.Instant;

/**
 * The state of the paced reads (the for-sale read and the wanted-list store read).
 *
 * @param readsAnswered     reads BrickLink answered, since the gateway started
 * @param readsRefused      reads BrickLink refused, since the gateway started
 * @param lastReadAt        when the last read finished, or null
 * @param lastHttpStatus    what BrickLink answered to the last read since the start, or null
 * @param suspendedUntil    until when reads are off after a refusal, or null when they are on
 * @param minGapSeconds     shortest pause between two reads
 * @param maxGapSeconds     longest pause between two reads
 * @param budget            most reads within one budget window
 * @param budgetWindowHours length of the budget window
 * @param readsInWindow     reads sent within the window that ends now; kept across a restart
 * @param budgetSpentUntil  when the next read may go out, or null while the budget is not spent
 */
public record ForSaleStatus(long readsAnswered, long readsRefused, Instant lastReadAt, Integer lastHttpStatus,
                            Instant suspendedUntil, double minGapSeconds, double maxGapSeconds, int budget,
                            double budgetWindowHours, int readsInWindow, Instant budgetSpentUntil) {
}
