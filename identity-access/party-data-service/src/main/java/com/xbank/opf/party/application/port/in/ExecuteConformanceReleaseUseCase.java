package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.ConformanceRunRecord;
import java.util.List;

public interface ExecuteConformanceReleaseUseCase {
    ConformanceRunRecord executeReleaseConformance(
            String idempotencyKey,
            String specRelease,
            String mode,
            String tppOrganisationId
    );

    List<ConformanceRunRecord> listConformanceRuns();
}
