package io.confluent.parallelconsumer.state;

/*-
 * Copyright (C) 2026 Antony Stubbs and contributors
 */

import ch.qos.logback.classic.Level;
import io.confluent.csid.utils.LogCapture;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.google.common.truth.Truth.assertThat;

/**
 * The dropped-batch warning is a contract with the operator: it has to identify <em>which</em> records were dropped
 * without growing with {@code max.poll.records}. Interpolating the batch itself produced a line log tooling truncated
 * (#169 / upstream #631), so the shape of the line is asserted here, not just the fact that something was logged.
 *
 * @author Antony Stubbs
 */
class RemovedPartitionStateTest {

    private static final TopicPartition TP = new TopicPartition("input-topic", 3);

    @Test
    void droppedBatchIsWarnedAsABoundedSummary() {
        var batch = new PolledTestBatch(new ModelUtils(), TP, 100, 599);
        var state = new RemovedPartitionState<String, String>();

        List<String> warnings;
        List<String> debugLines;
        try (var logs = LogCapture.of(RemovedPartitionState.class)) {
            state.maybeRegisterNewPollBatchAsWork(batch.polledRecordBatch.records(TP));
            warnings = logs.messagesAt(Level.WARN);
            debugLines = logs.messagesAt(Level.DEBUG);
        }

        assertThat(warnings).hasSize(1);
        String warning = warnings.get(0);

        // what an operator needs: which partition, how many records, which offsets, which assignment generation
        assertThat(warning).contains("input-topic-3: 500 records, offsets 100-599");
        assertThat(warning).contains("epoch at poll: 0");
        // ...and NOT the batch itself - 500 records rendered would run to tens of thousands of characters
        assertThat(warning.length()).isLessThan(200);

        // the full detail is still reachable, one level down
        assertThat(debugLines).hasSize(1);
        assertThat(debugLines.get(0)).startsWith("Dropped polled record batch in full:");
        assertThat(debugLines.get(0)).contains("topicPartition=input-topic-3");
    }

}
