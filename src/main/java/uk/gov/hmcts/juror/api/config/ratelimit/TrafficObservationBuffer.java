package uk.gov.hmcts.juror.api.config.ratelimit;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

final class TrafficObservationBuffer {
    private static final int MAX_BUFFERED_SECONDS = 120;
    private static final int WORKLOAD_COUNT = TrafficWorkload.values().length;

    // Access to the map and its mutable counts shares one lock with draining.
    @SuppressWarnings("PMD.UseConcurrentHashMap")
    private final Map<Long, long[]> countsBySecond = new LinkedHashMap<>();
    private final ReentrantLock lock = new ReentrantLock();
    private final Clock clock;
    private long dropped;

    TrafficObservationBuffer(Clock clock) {
        this.clock = clock;
    }

    void record(TrafficWorkload workload) {
        lock.lock();
        try {
            long second = clock.instant().getEpochSecond();
            long[] counts = countsBySecond.get(second);
            if (counts == null) {
                if (countsBySecond.size() >= MAX_BUFFERED_SECONDS) {
                    dropped++;
                    return;
                }
                counts = new long[WORKLOAD_COUNT];
                countsBySecond.put(second, counts);
            }
            counts[workload.ordinal()]++;
            counts[TrafficWorkload.TOTAL.ordinal()]++;
        } finally {
            lock.unlock();
        }
    }

    @SuppressWarnings("PMD.UseConcurrentHashMap") // The drained map belongs to the collector thread.
    Batch drain(long second) {
        Map<Long, long[]> completed = new LinkedHashMap<>();
        lock.lock();
        try {
            countsBySecond.entrySet().removeIf(entry -> {
                if (entry.getKey() >= second) {
                    return false;
                }
                completed.put(entry.getKey(), entry.getValue());
                return true;
            });
            Batch batch = new Batch(completed, dropped);
            dropped = 0;
            return batch;
        } finally {
            lock.unlock();
        }
    }

    record Batch(Map<Long, long[]> counts, long dropped) {
    }
}
