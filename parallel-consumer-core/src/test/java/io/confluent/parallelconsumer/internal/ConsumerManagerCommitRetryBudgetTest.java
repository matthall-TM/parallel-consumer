package io.confluent.parallelconsumer.internal;

/*-
 * Copyright (C) 2026 Antony Stubbs and contributors
 */

import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.consumer.OffsetResetStrategy;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static pl.tlinkowski.unij.api.UniMaps.of;

/**
 * {@code offsetCommitTimeout} must bound the <b>whole</b> commit, not each individual attempt.
 * <p>
 * This is the "the broker is actually down" case behind the commit-response timeout reports (astubbs#177,
 * confluentinc#833). {@link ConsumerManager#commitSync(Map)} retries Kafka's
 * {@link TimeoutException} and is documented as honouring the user's {@code offsetCommitTimeout}
 * before giving up. It measured that budget from a start instant captured <em>inside</em> the retry
 * loop, so every attempt reset it: whenever a single {@code commitSync} attempt failed faster than the
 * budget - which is the normal shape of a fast connection failure, and is guaranteed whenever
 * {@code default.api.timeout.ms} is below {@code offsetCommitTimeout} - the comparison could never
 * become false and the loop retried forever, with no backoff. PC then neither committed nor failed:
 * the broker-poll thread spun inside one {@code commitSync} call while the control thread waited out
 * its commit response, which is the reported symptom arriving by a different road.
 * <p>
 * It only <em>looked</em> bounded because the shipped defaults hide it - a single attempt blocks for
 * {@code default.api.timeout.ms} (60s), which already exceeds the default 10s budget, so the first
 * comparison fails and it gives up after one try.
 * <p>
 * {@link ConsumerManager#poll(Duration)} got the same pattern right, capturing {@code pollStarted}
 * outside its retry loop, which is the strongest evidence the difference was accidental.
 */
@Slf4j
@Timeout(60)
class ConsumerManagerCommitRetryBudgetTest {

    private static final TopicPartition TP = new TopicPartition("ConsumerManagerCommitRetryBudgetTest", 0);

    private static final Duration COMMIT_BUDGET = Duration.ofMillis(500);

    /** Each failing attempt burns this much of the budget. */
    private static final Duration ATTEMPT_DURATION = Duration.ofMillis(100);

    /**
     * Escape hatch so an unbounded loop <b>fails</b> rather than hangs: past this, the mock starts
     * succeeding. Far more attempts than the budget can pay for, so reaching it means the budget was
     * never enforced.
     */
    private static final int ATTEMPTS_BEFORE_MOCK_RELENTS = 50;

    /**
     * Generous ceiling on {@code COMMIT_BUDGET / ATTEMPT_DURATION} (= 5). Only an upper bound, so a
     * loaded machine taking longer per attempt just uses fewer of them - it cannot flake this.
     */
    private static final int ATTEMPT_LIMIT = 15;

    @Test
    void commitSyncGivesUpOnceTheWholeOffsetCommitTimeoutIsSpent() {
        final AtomicInteger attempts = new AtomicInteger();

        var mockConsumer = new MockConsumer<String, String>(OffsetResetStrategy.EARLIEST) {
            @Override
            public synchronized void commitSync(Map<TopicPartition, OffsetAndMetadata> offsets) {
                if (attempts.incrementAndGet() > ATTEMPTS_BEFORE_MOCK_RELENTS) {
                    log.warn("Mock relenting after {} attempts - the retry budget was never enforced", attempts.get());
                    super.commitSync(offsets);
                    return;
                }
                sleep(ATTEMPT_DURATION);
                throw new TimeoutException("Broker unreachable (mocking)");
            }
        };

        var consumerManager = new ConsumerManager<>(mockConsumer,
                COMMIT_BUDGET,
                Duration.ofSeconds(30), // sasl budget - not under test, kept clear of the commit budget
                Duration.ofMillis(10));

        var offsets = of(TP, new OffsetAndMetadata(1L));

        assertThrows(TimeoutException.class, () -> consumerManager.commitSync(offsets),
                "a permanently timing-out commit must surface the TimeoutException once the budget is spent, " +
                        "not retry forever");

        assertThat(attempts.get()).isAtMost(ATTEMPT_LIMIT);
        assertThat(attempts.get()).isAtLeast(2); // it must still RETRY - giving up on the first attempt is the other failure
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while mocking a slow commit", e);
        }
    }
}
