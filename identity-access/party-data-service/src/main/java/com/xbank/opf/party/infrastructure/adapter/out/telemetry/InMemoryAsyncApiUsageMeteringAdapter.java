package com.xbank.opf.party.infrastructure.adapter.out.telemetry;

import com.xbank.opf.party.domain.model.ApiCallUsageEvent;
import com.xbank.opf.party.domain.model.ApiUsageMeteringException;
import com.xbank.opf.party.domain.model.MeteringRecordState;
import com.xbank.opf.party.domain.port.out.ApiUsageMeteringPort;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import org.springframework.stereotype.Component;

/**
 * Non-blocking asynchronous API usage metering adapter.
 * Hot-path completion events are buffered in memory with zero storage read queries
 * and aggregated asynchronously into per-(billingPeriod, tppId, endpoint) rollups.
 */
@Component
public class InMemoryAsyncApiUsageMeteringAdapter implements ApiUsageMeteringPort {

    private record RollupKey(String tppId, String endpoint) {
    }

    private static final class OutcomeCounters {
        private final LongAdder success = new LongAdder();
        private final LongAdder clientError = new LongAdder();
        private final LongAdder serverError = new LongAdder();
    }

    private final Object enqueueMonitor = new Object();
    private final ConcurrentHashMap<String, MeteringRecordState> seenEventStates = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<ApiCallUsageEvent> pendingQueue = new ConcurrentLinkedQueue<>();
    private final AtomicInteger pendingDepth = new AtomicInteger(0);
    private final ConcurrentHashMap<String, ConcurrentHashMap<RollupKey, OutcomeCounters>> periodRollups =
            new ConcurrentHashMap<>();
    private final AtomicLong reportReadQueries = new AtomicLong(0L);

    @Override
    public EnqueueOutcome enqueueCompletedCall(ApiCallUsageEvent event, int maxQueueDepth) {
        synchronized (enqueueMonitor) {
            MeteringRecordState existing = seenEventStates.get(event.eventId());
            if (existing != null) {
                return new EnqueueOutcome(true, existing);
            }
            if (pendingDepth.get() >= maxQueueDepth) {
                throw ApiUsageMeteringException.limitExceeded(
                        "METERING_QUEUE_FULL",
                        "Asynchronous metering queue capacity reached: " + maxQueueDepth
                );
            }
            seenEventStates.put(event.eventId(), MeteringRecordState.QUEUED);
            pendingQueue.offer(event);
            pendingDepth.incrementAndGet();
            return new EnqueueOutcome(false, MeteringRecordState.QUEUED);
        }
    }

    @Override
    public int drainPendingEvents() {
        int drained = 0;
        ApiCallUsageEvent event;
        while ((event = pendingQueue.poll()) != null) {
            pendingDepth.decrementAndGet();
            ConcurrentHashMap<RollupKey, OutcomeCounters> bucket =
                    periodRollups.computeIfAbsent(event.billingPeriod(), p -> new ConcurrentHashMap<>());
            OutcomeCounters counters =
                    bucket.computeIfAbsent(new RollupKey(event.tppId(), event.endpoint()), k -> new OutcomeCounters());
            switch (event.outcome()) {
                case SUCCESS -> counters.success.increment();
                case CLIENT_ERROR -> counters.clientError.increment();
                case SERVER_ERROR -> counters.serverError.increment();
            }
            seenEventStates.put(event.eventId(), MeteringRecordState.AGGREGATED);
            drained++;
        }
        return drained;
    }

    @Override
    public List<AggregatedEndpointCounts> readPeriodRollups(String billingPeriod, Optional<String> tppIdFilter) {
        reportReadQueries.incrementAndGet();
        ConcurrentHashMap<RollupKey, OutcomeCounters> bucket = periodRollups.get(billingPeriod);
        if (bucket == null || bucket.isEmpty()) {
            return List.of();
        }
        List<AggregatedEndpointCounts> snapshot = new ArrayList<>(bucket.size());
        for (Map.Entry<RollupKey, OutcomeCounters> entry : bucket.entrySet()) {
            RollupKey key = entry.getKey();
            if (tppIdFilter.isPresent() && !tppIdFilter.get().equals(key.tppId())) {
                continue;
            }
            OutcomeCounters counters = entry.getValue();
            snapshot.add(new AggregatedEndpointCounts(
                    key.tppId(),
                    key.endpoint(),
                    counters.success.sum(),
                    counters.clientError.sum(),
                    counters.serverError.sum()
            ));
        }
        snapshot.sort(Comparator.comparing(AggregatedEndpointCounts::tppId)
                .thenComparing(AggregatedEndpointCounts::endpoint));
        return List.copyOf(snapshot);
    }

    @Override
    public int pendingQueueDepth() {
        return Math.max(0, pendingDepth.get());
    }

    @Override
    public long hotPathQueryCount() {
        return 0L;
    }

    @Override
    public long reportReadQueryCount() {
        return reportReadQueries.get();
    }
}
