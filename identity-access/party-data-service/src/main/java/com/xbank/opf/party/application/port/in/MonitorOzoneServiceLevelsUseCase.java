package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.OzoneSampleIngestionReceipt;
import com.xbank.opf.party.domain.model.OzoneSloEvaluationReport;
import com.xbank.opf.party.domain.model.OzoneTrafficSample;
import com.xbank.opf.party.domain.model.ReleaseRolloutControlRecord;
import com.xbank.opf.party.domain.model.RolloutStageState;
import java.util.Optional;

/**
 * Inbound port for OPF-75 UAE Open Finance v2.1 Ozone Connect SLO monitoring and automatic staged-rollout rollback.
 */
public interface MonitorOzoneServiceLevelsUseCase {

    OzoneSampleIngestionReceipt recordTrafficSample(OzoneTrafficSample sample);

    ReleaseRolloutControlRecord transitionReleaseStage(
            String idempotencyKey,
            String releaseId,
            RolloutStageState targetStage
    );

    OzoneSloEvaluationReport evaluateServiceLevels(Optional<String> evaluationIdempotencyKey);
}
