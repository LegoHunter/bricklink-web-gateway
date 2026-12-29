package io.legohunter.bricklink.webgateway.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the paced reads (the for-sale read and the wanted-list store read), bound from
 * {@code bricklink.web-gateway.for-sale.*}.
 *
 * <p>BrickLink refuses a client that asks its marketplace search too often, and after a burst it
 * refused every request from the home network for hours. So the pace and the amount are set here, in
 * the gateway, and not by the caller.
 *
 * @param minGap       Shortest pause between two reads.
 * @param maxGap       Longest pause between two reads. Each pause is drawn at random between the two.
 * @param suspension   How long reads stay off after BrickLink refused one.
 * @param budget       Most reads sent to BrickLink within one budget window. Set it below the number
 *                     at which BrickLink refuses, so that a refusal does not happen.
 * @param budgetWindow The time the budget is counted over. It moves: a read counts until it is this old.
 * @param stateFile    File that keeps the suspension and the reads of the window across a restart.
 *                     Empty keeps them in memory only.
 */
@ConfigurationProperties(prefix = "bricklink.web-gateway.for-sale")
public record ForSaleProperties(
        @DefaultValue("7s") Duration minGap,
        @DefaultValue("12s") Duration maxGap,
        @DefaultValue("12h") Duration suspension,
        @DefaultValue("100") int budget,
        @DefaultValue("24h") Duration budgetWindow,
        @DefaultValue("") String stateFile) {

    public ForSaleProperties {
        if (minGap.isNegative() || maxGap.compareTo(minGap) < 0) {
            throw new IllegalArgumentException("for-sale.min-gap must not be negative and max-gap not below it");
        }
        if (suspension.isNegative()) {
            throw new IllegalArgumentException("for-sale.suspension must not be negative");
        }
        if (budget < 1 || budgetWindow.isNegative() || budgetWindow.isZero()) {
            throw new IllegalArgumentException("for-sale.budget must be at least 1 and budget-window above zero");
        }
    }
}
