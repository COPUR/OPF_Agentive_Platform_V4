package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.ApiCallUsageEvent;
import com.xbank.opf.party.domain.model.MeteringRecordState;
import java.util.List;
import java.util.Optional;

/**
 * Outbound port for non-blocking hot-path API call queueing and asynchronous rollup aggregation.
 */
public interface ApiUsageMeteringPort {

    record EnqueueOutcome(boolean duplicate, MeteringRecordState state) {
    }

    record AggregatedEndpointCounts(
            String tppId,
            String endpoint,
            long successCalls,
            long clientErrorCalls,
            long serverErrorCalls
    ) {
    }

    EnqueueOutcome enqueueCompletedCall(ApiCallUsageEvent event, int maxQueueDepth);

    int drainPendingEvents();

    List<AggregatedEndpointCounts> readPeriodRollups(String billingPeriod, Optional<String> tppIdFilter);

    int pendingQueueDepth();

    long hotPathQueryCount();

    long reportReadQueryCount();
}
