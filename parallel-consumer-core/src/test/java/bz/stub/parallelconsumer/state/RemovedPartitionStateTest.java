package bz.stub.parallelconsumer.state;

/*-
 * Copyright (C) 2026 Antony Stubbs and contributors
 */

import ch.qos.logback.classic.Level;
import bz.stub.parallelconsumer.internal.utils.LogCapture;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;

import static com.google.common.truth.Truth.assertThat;

/**
 * The dropped-batch warning is a contract with the operator: it has to identify <em>which</em> records were dropped
 * without growing with {@code max.poll.records}. Interpolating the batch itself produced a line log tooling truncated
 * (astubbs#169 / confluentinc#631), so the shape of the line is asserted here, not just the fact that something was
 * logged.
 * <p>
 * {@link RemovedPartitionState}'s logger is shared by every instance in the JVM, and the suite runs concurrently
 * ({@code junit-platform.properties} sets {@code parallel.mode.default=concurrent}), so any other test that revokes a
 * partition mid-poll can land a line in this capture. Lines are therefore matched on this test's own unique topic
 * before being counted - which keeps "exactly one warning was emitted for this batch" exact, rather than relaxing it
 * to "at least one".
 *
 * @author Antony Stubbs
 */
class RemovedPartitionStateTest {

    /**
     * Unique per run, so a concurrent test's dropped batch cannot be mistaken for this one's.
     */
    private static final TopicPartition TP = new TopicPartition("removed-partition-state-test-" + Math.random(), 3);

    @Test
    void droppedBatchIsWarnedAsABoundedSummary() {
        var batch = new PolledTestBatch(new ModelUtils(), TP, 100, 599);
        var state = new RemovedPartitionState<String, String>();

        List<String> warnings;
        List<String> debugLines;
        try (var logs = LogCapture.of(RemovedPartitionState.class)) {
            state.maybeRegisterNewPollBatchAsWork(batch.polledRecordBatch.records(TP));
            warnings = mine(logs.messagesAt(Level.WARN));
            debugLines = mine(logs.messagesAt(Level.DEBUG));
        }

        assertThat(warnings).hasSize(1);
        String warning = warnings.get(0);

        // what an operator needs: which partition, how many records, which offsets, which assignment generation
        assertThat(warning).contains(TP + ": 500 records, offsets 100-599");
        assertThat(warning).contains("epoch at poll: 0");
        // ...and NOT the batch itself - 500 records rendered would run to tens of thousands of characters.
        // The budget is relative to the partition name because this test deliberately uses a long unique one; what
        // is being pinned is that nothing in the line scales with the 500 records.
        assertThat(warning.length()).isLessThan(200 + TP.toString().length());

        // the full detail is still reachable, one level down
        assertThat(debugLines).hasSize(1);
        assertThat(debugLines.get(0)).startsWith("Dropped polled record batch in full:");
        assertThat(debugLines.get(0)).contains("topicPartition=" + TP);
    }

    /**
     * @return only the lines about this test's own partition - the logger is shared JVM-wide
     */
    private List<String> mine(List<String> messages) {
        return messages.stream().filter(message -> message.contains(TP.topic())).collect(Collectors.toList());
    }

}
