package io.legohunter.bricklink.webgateway.forsale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import io.legohunter.bricklink.webgateway.config.ForSaleProperties;
import io.legohunter.bricklink.webgateway.forsale.ForSaleExceptions.ForSaleSuspendedException;
import org.junit.jupiter.api.Test;

/** The pace and the suspension of the for-sale reads, with a clock the test moves. */
class ForSaleGateTest {

    private static final Instant START = Instant.parse("2026-12-29T16:00:00Z");

    private Instant now = START;
    private double draw;
    private final List<Duration> slept = new ArrayList<>();
    private final Clock clock = new Clock() {
        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }
    };
    private final ForSaleGate gate = new ForSaleGate(
            new ForSaleProperties(Duration.ofSeconds(7), Duration.ofSeconds(12), Duration.ofHours(12)), clock,
            slept::add, () -> draw);

    @Test
    void theFirstReadDoesNotWait() throws Exception {
        gate.awaitTurn();

        assertThat(slept).isEmpty();
    }

    @Test
    void thePauseIsDrawnBetweenTheShortestAndTheLongestGap() throws Exception {
        gate.answered();
        draw = 0.0;
        gate.awaitTurn();
        draw = 0.5;
        gate.awaitTurn();
        draw = 1.0;
        gate.awaitTurn();

        assertThat(slept).containsExactly(Duration.ofSeconds(7), Duration.ofMillis(9500), Duration.ofSeconds(12));
    }

    @Test
    void timeAlreadyPassedSinceTheLastReadCountsTowardsThePause() throws Exception {
        gate.answered();
        now = START.plusSeconds(4);
        draw = 0.0;
        gate.awaitTurn();
        now = START.plusSeconds(60);
        gate.awaitTurn();

        assertThat(slept).containsExactly(Duration.ofSeconds(3));
    }

    @Test
    void aReadThatFailedStillStartsThePause() throws Exception {
        gate.failed();
        draw = 0.0;
        gate.awaitTurn();

        assertThat(slept).containsExactly(Duration.ofSeconds(7));
    }

    @Test
    void aRefusalShutsTheGateForTheSuspensionTimeAndThenItOpensAgain() {
        gate.answered();
        gate.requireOpen();

        Instant until = gate.refused(403);

        assertThat(until).isEqualTo(START.plus(Duration.ofHours(12)));
        assertThatThrownBy(gate::requireOpen).isInstanceOf(ForSaleSuspendedException.class)
                .hasMessageContaining("2026-12-30T04:00:00Z");
        now = until.minusSeconds(1);
        assertThatThrownBy(gate::requireOpen).isInstanceOf(ForSaleSuspendedException.class);
        assertThat(gate.status().suspendedUntil()).isEqualTo(until);

        now = until;
        gate.requireOpen();
        assertThat(gate.status().suspendedUntil()).isNull();
    }

    @Test
    void theStatusCountsAnsweredAndRefusedReads() {
        gate.answered();
        gate.answered();
        now = START.plusSeconds(30);
        gate.refused(403);

        ForSaleStatus status = gate.status();
        assertThat(status.readsAnswered()).isEqualTo(2);
        assertThat(status.readsRefused()).isEqualTo(1);
        assertThat(status.lastReadAt()).isEqualTo(START.plusSeconds(30));
        assertThat(status.lastHttpStatus()).isEqualTo(403);
        assertThat(status.minGapSeconds()).isEqualTo(7.0);
        assertThat(status.maxGapSeconds()).isEqualTo(12.0);
    }

    @Test
    void aLongestGapBelowTheShortestIsRefusedAtStartup() {
        assertThatThrownBy(() -> new ForSaleProperties(Duration.ofSeconds(12), Duration.ofSeconds(7), Duration.ofHours(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
