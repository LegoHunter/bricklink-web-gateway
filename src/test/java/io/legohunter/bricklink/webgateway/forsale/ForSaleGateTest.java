package io.legohunter.bricklink.webgateway.forsale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import io.legohunter.bricklink.webgateway.config.ForSaleProperties;
import io.legohunter.bricklink.webgateway.forsale.ForSaleExceptions.ForSaleBudgetSpentException;
import io.legohunter.bricklink.webgateway.forsale.ForSaleExceptions.ForSaleSuspendedException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The pace, the budget and the suspension of the paced reads, with a clock the test moves. */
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
    private final ForSaleProperties properties = new ForSaleProperties(Duration.ofSeconds(7), Duration.ofSeconds(12),
            Duration.ofHours(12), 3, Duration.ofHours(24), "");
    private final ForSaleGate gate = gate(new ForSaleStateStore((Path) null));

    @TempDir
    Path folder;

    private ForSaleGate gate(ForSaleStateStore store) {
        return new ForSaleGate(properties, clock, store, slept::add, () -> draw);
    }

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
        assertThatThrownBy(() -> new ForSaleProperties(Duration.ofSeconds(12), Duration.ofSeconds(7), Duration.ofHours(1),
                100, Duration.ofHours(24), "")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ForSaleProperties(Duration.ofSeconds(7), Duration.ofSeconds(12), Duration.ofHours(1),
                0, Duration.ofHours(24), "")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theBudgetShutsTheGateUntilTheOldestReadLeavesTheWindow() {
        gate.answered();
        now = START.plusSeconds(600);
        gate.answered();
        now = START.plusSeconds(1200);
        gate.requireOpen();
        gate.failed();

        // Three reads were sent, the third without an answer: BrickLink may have seen it.
        assertThatThrownBy(gate::requireOpen).isInstanceOf(ForSaleBudgetSpentException.class)
                .hasMessageContaining("3 reads in 24 hours").hasMessageContaining("2026-12-30T16:00:00Z");
        assertThat(gate.status().readsInWindow()).isEqualTo(3);
        assertThat(gate.status().budgetSpentUntil()).isEqualTo(START.plus(Duration.ofHours(24)));

        now = START.plus(Duration.ofHours(24)).minusSeconds(1);
        assertThatThrownBy(gate::requireOpen).isInstanceOf(ForSaleBudgetSpentException.class);

        now = START.plus(Duration.ofHours(24));
        gate.requireOpen();
        assertThat(gate.status().readsInWindow()).isEqualTo(2);
        assertThat(gate.status().budgetSpentUntil()).isNull();
    }

    @Test
    void aRestartKeepsTheSuspensionTheReadsOfTheWindowAndThePause() throws Exception {
        Path file = folder.resolve("state").resolve("paced-reads-state.json");
        ForSaleGate before = gate(new ForSaleStateStore(file));
        before.answered();
        now = START.plusSeconds(10);
        Instant until = before.refused(403);

        ForSaleGate after = gate(new ForSaleStateStore(file));

        assertThatThrownBy(after::requireOpen).isInstanceOf(ForSaleSuspendedException.class);
        assertThat(after.status().suspendedUntil()).isEqualTo(until);
        assertThat(after.status().readsInWindow()).isEqualTo(2);
        // The counters are of this start; the pause goes on from the last read before it.
        assertThat(after.status().readsRefused()).isZero();
        assertThat(after.status().lastReadAt()).isEqualTo(START.plusSeconds(10));
        draw = 0.0;
        after.awaitTurn();
        assertThat(slept).containsExactly(Duration.ofSeconds(7));
    }

    @Test
    void aStateFileThatCannotBeReadStartsTheGateSuspended() throws Exception {
        Path file = folder.resolve("paced-reads-state.json");
        Files.writeString(file, "{\"sent\": [\"not a time\"]");

        ForSaleGate started = gate(new ForSaleStateStore(file));

        assertThatThrownBy(started::requireOpen).isInstanceOf(ForSaleSuspendedException.class);
        assertThat(started.status().suspendedUntil()).isEqualTo(START.plus(Duration.ofHours(12)));
        // The file is written anew, so the next start reads the suspension from it.
        assertThat(gate(new ForSaleStateStore(file)).status().suspendedUntil()).isEqualTo(START.plus(Duration.ofHours(12)));
    }

    @Test
    void withoutAStateFileNothingIsKept() {
        gate.refused(403);

        ForSaleGate after = gate(new ForSaleStateStore((Path) null));

        after.requireOpen();
        assertThat(after.status().readsInWindow()).isZero();
    }
}
