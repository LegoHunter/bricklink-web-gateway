package io.legohunter.bricklink.webgateway.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the for-sale read, bound from {@code bricklink.web-gateway.for-sale.*}.
 *
 * <p>BrickLink refuses a client that asks its for-sale search too often, and after a burst it refused
 * every request from the home network for hours. So the pace is set here, in the gateway, and not by
 * the caller.
 *
 * @param minGap     Shortest pause between two for-sale reads.
 * @param maxGap     Longest pause between two for-sale reads. Each pause is drawn at random between the two.
 * @param suspension How long for-sale reads stay off after BrickLink refused one.
 */
@ConfigurationProperties(prefix = "bricklink.web-gateway.for-sale")
public record ForSaleProperties(
        @DefaultValue("7s") Duration minGap,
        @DefaultValue("12s") Duration maxGap,
        @DefaultValue("12h") Duration suspension) {

    public ForSaleProperties {
        if (minGap.isNegative() || maxGap.compareTo(minGap) < 0) {
            throw new IllegalArgumentException("for-sale.min-gap must not be negative and max-gap not below it");
        }
        if (suspension.isNegative()) {
            throw new IllegalArgumentException("for-sale.suspension must not be negative");
        }
    }
}
