package com.xbank.opf.party.infrastructure.adapter.out.telemetry;

import com.xbank.opf.party.domain.model.OzoneSloAlert;
import com.xbank.opf.party.domain.model.OzoneSloException;
import com.xbank.opf.party.domain.model.OzoneTrafficSample;
import com.xbank.opf.party.domain.model.ReleaseRolloutControlRecord;
import com.xbank.opf.party.domain.model.RolloutStageState;
import com.xbank.opf.party.domain.port.out.OzoneSloMonitoringPort;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

/**
 * Thread-safe bounded in-memory telemetry and rollout state adapter for OPF-75 Ozone Connect SLO monitoring.
 * Hot-path sample recording executes zero storage read queries.
 */
@Component
public class InMemoryOzoneSloMonitoringAdapter implements OzoneSloMonitoringPort {

    private final Object sampleLock = new Object();
    private final Object alertLock = new Object();
    private final LinkedHashMap<String, OzoneTrafficSample> samplesById = new LinkedHashMap<>();
    private final LinkedHashMap<String, OzoneSloAlert> alertsByDedupeKey = new LinkedHashMap<>();
    private final Map<String, ReleaseRolloutControlRecord> transitionsByKey = new ConcurrentHashMap<>();
    private final AtomicReference<ReleaseRolloutControlRecord> rolloutState = new AtomicReference<>(
            new ReleaseRolloutControlRecord(null, RolloutStageState.STABLE_IDLE, true, null, Instant.EPOCH)
    );
    private final AtomicLong snapshotReads = new AtomicLong(0L);

    @Override
    public boolean recordSample(OzoneTrafficSample sample, int maxSamples) {
        synchronized (sampleLock) {
            if (samplesById.containsKey(sample.sampleId())) {
                return false;
            }
            if (samplesById.size() >= maxSamples) {
                throw OzoneSloException.limitExceeded(
                        "OZONE_SLO_CAPACITY_EXCEEDED",
                        "Ozone Connect sample buffer capacity reached: " + maxSamples
                );
            }
            samplesById.put(sample.sampleId(), sample);
            return true;
        }
    }

    @Override
    public List<OzoneTrafficSample> readSamplesSnapshot() {
        snapshotReads.incrementAndGet();
        synchronized (sampleLock) {
            return List.copyOf(samplesById.values());
        }
    }

    @Override
    public ReleaseRolloutControlRecord currentRolloutState() {
        return rolloutState.get();
    }

    @Override
    public Optional<ReleaseRolloutControlRecord> findTransitionByIdempotencyKey(String idempotencyKey) {
        return Optional.ofNullable(transitionsByKey.get(idempotencyKey));
    }

    @Override
    public ReleaseRolloutControlRecord saveRolloutState(String idempotencyKey, ReleaseRolloutControlRecord state) {
        rolloutState.set(state);
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            transitionsByKey.put(idempotencyKey, state);
        }
        return state;
    }

    @Override
    public OzoneSloAlert appendAlertIfAbsent(String dedupeKey, OzoneSloAlert alert, int maxAlerts) {
        synchronized (alertLock) {
            OzoneSloAlert existing = alertsByDedupeKey.get(dedupeKey);
            if (existing != null) {
                return existing;
            }
            if (alertsByDedupeKey.size() >= maxAlerts) {
                throw OzoneSloException.limitExceeded(
                        "OZONE_ALERT_CAPACITY_EXCEEDED",
                        "Ozone Connect SLO alert buffer capacity reached: " + maxAlerts
                );
            }
            alertsByDedupeKey.put(dedupeKey, alert);
            return alert;
        }
    }

    @Override
    public List<OzoneSloAlert> listAlerts() {
        synchronized (alertLock) {
            return List.copyOf(new ArrayList<>(alertsByDedupeKey.values()));
        }
    }

    @Override
    public long hotPathQueryCount() {
        return 0L;
    }

    @Override
    public long snapshotReadQueryCount() {
        return snapshotReads.get();
    }
}
