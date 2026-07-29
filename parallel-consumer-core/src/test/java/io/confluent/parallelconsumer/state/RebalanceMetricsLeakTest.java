package io.confluent.parallelconsumer.state;

/*-
 * Copyright (C) 2020-2026 Confluent, Inc. and contributors
 */

import io.confluent.parallelconsumer.ParallelConsumerOptions;
import io.confluent.parallelconsumer.internal.PCModuleTestEnv;
import io.confluent.parallelconsumer.metrics.PCMetrics;
import io.micrometer.core.instrument.Meter;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetResetStrategy;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import pl.tlinkowski.unij.api.UniLists;

import java.lang.reflect.Field;
import java.util.Set;

import static com.google.common.truth.Truth.assertWithMessage;

/**
 * Regression for #859 via the real rebalance path: repeated partition assign/revoke cycles must not
 * grow {@link PCMetrics}'s registered-meter tracking set. Before the fix, {@link PartitionStateManager}
 * created a throwaway {@code OffsetMapCodecManager} on every assignment (each re-registering the
 * offset-encoding meters) and the tracking collection was a {@code List}, so the set grew unbounded
 * across rebalances. The fix caches the codec manager (#57) and dedupes the tracking set (#859).
 *
 * <p>Runs {@link ExecutionMode#SAME_THREAD} because {@link WorkContainer} holds static module state
 * (same reason as {@link WorkManagerTest}).
 *
 * @see PartitionStateManager
 * @see io.confluent.parallelconsumer.metrics.PCMetricsTest859
 */
@Execution(ExecutionMode.SAME_THREAD)
@Slf4j
class RebalanceMetricsLeakTest {

    static final String INPUT_TOPIC = "input";

    @Test
    void repeatedRebalancesDoNotGrowRegisteredMeters() {
        var mockConsumer = new MockConsumer<String, String>(OffsetResetStrategy.EARLIEST);
        var options = ParallelConsumerOptions.<String, String>builder().consumer(mockConsumer).build();
        var module = new PCModuleTestEnv(options);
        var wm = module.workManager();
        module.setWorkManager(wm);

        var tp = UniLists.of(new TopicPartition(INPUT_TOPIC, 0));

        // One full cycle to reach steady state (first assign registers per-partition + codec meters).
        wm.onPartitionsAssigned(tp);
        wm.onPartitionsRevoked(tp);
        int steadyState = registeredMeterCount(module.pcMetrics());
        log.info("Registered meters at steady state: {}", steadyState);

        // Many more rebalances must not add to the tracking set.
        for (int i = 0; i < 50; i++) {
            wm.onPartitionsAssigned(tp);
            wm.onPartitionsRevoked(tp);
        }

        assertWithMessage("registeredMeters grew across 50 assign/revoke cycles - PCMetrics leak (#859) has regressed")
                .that(registeredMeterCount(module.pcMetrics()))
                .isEqualTo(steadyState);
    }

    private int registeredMeterCount(PCMetrics pcMetrics) {
        return getRegisteredMeters(pcMetrics).size();
    }

    @SuppressWarnings("unchecked")
    private Set<Meter.Id> getRegisteredMeters(PCMetrics pcMetrics) {
        try {
            Field field = PCMetrics.class.getDeclaredField("registeredMeters");
            field.setAccessible(true);
            return (Set<Meter.Id>) field.get(pcMetrics);
        } catch (Exception e) {
            throw new RuntimeException("Failed to access registeredMeters field", e);
        }
    }
}
