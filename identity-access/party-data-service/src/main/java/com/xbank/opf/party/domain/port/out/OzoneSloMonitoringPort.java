package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.OzoneSloAlert;
import com.xbank.opf.party.domain.model.OzoneTrafficSample;
import com.xbank.opf.party.domain.model.ReleaseRolloutControlRecord;
import java.util.List;
import java.util.Optional;

/**
 * Outbound port for non-blocking Ozone Connect traffic sample buffering, rollout state control, and alert storage.
 */
public interface OzoneSloMonitoringPort {

    boolean recordSample(OzoneTrafficSample sample, int maxSamples);

    List<OzoneTrafficSample> readSamplesSnapshot();

    ReleaseRolloutControlRecord currentRolloutState();

    Optional<ReleaseRolloutControlRecord> findTransitionByIdempotencyKey(String idempotencyKey);

    ReleaseRolloutControlRecord saveRolloutState(String idempotencyKey, ReleaseRolloutControlRecord state);

    OzoneSloAlert appendAlertIfAbsent(String dedupeKey, OzoneSloAlert alert, int maxAlerts);

    List<OzoneSloAlert> listAlerts();

    long hotPathQueryCount();

    long snapshotReadQueryCount();
}
