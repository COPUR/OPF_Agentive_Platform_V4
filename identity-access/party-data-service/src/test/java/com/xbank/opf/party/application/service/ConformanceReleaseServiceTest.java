package com.xbank.opf.party.application.service;

import com.xbank.opf.party.domain.model.ConformanceConflictException;
import com.xbank.opf.party.domain.model.ConformanceFeatureDisabledException;
import com.xbank.opf.party.domain.model.ConformanceLimitExceededException;
import com.xbank.opf.party.domain.model.ConformanceRunRecord;
import com.xbank.opf.party.domain.model.ConformanceValidationException;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConformanceRepositoryAdapter;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("conformance"), @Tag("OPF-31")})
class ConformanceReleaseServiceTest {

    private InMemoryConformanceRepositoryAdapter repository;
    private ConformanceReleaseService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryConformanceRepositoryAdapter();
        service = new ConformanceReleaseService(repository, 3, true);
    }

    @Test
    void enforcesKillSwitchIdempotencyConflictAndReleaseValidation() {
        ConformanceReleaseService disabled = new ConformanceReleaseService(repository, 3, false);
        assertThatThrownBy(() -> disabled.listConformanceRuns())
                .isInstanceOf(ConformanceFeatureDisabledException.class);

        assertThatThrownBy(() -> service.executeReleaseConformance(
                "idem-bad-1", "v0.1", "CONTRACT_AND_BUDDY", "dir-1"))
                .isInstanceOf(ConformanceValidationException.class);

        ConformanceRunRecord r2 = service.executeReleaseConformance(
                "idem-r2-1", "R2", "CONTRACT_AND_BUDDY", "dir-1");
        assertThat(r2.specRelease()).isEqualTo("R2");
        assertThat(r2.verifiedJourneys()).containsExactly("OF-J1");

        // Idempotent replay returns same runId
        ConformanceRunRecord replay = service.executeReleaseConformance(
                "idem-r2-1", "R2", "CONTRACT_AND_BUDDY", "dir-1");
        assertThat(replay.runId()).isEqualTo(r2.runId());

        // Different payload under same Idempotency-Key triggers 409
        assertThatThrownBy(() -> service.executeReleaseConformance(
                "idem-r2-1", "v2.2", "CONTRACT_AND_BUDDY", "dir-1"))
                .isInstanceOf(ConformanceConflictException.class);

        ConformanceRunRecord v22 = service.executeReleaseConformance(
                "idem-v22-1", "v2.2", "CONTRACT_AND_BUDDY", "dir-1");
        assertThat(v22.verifiedJourneys()).contains("OF-J5", "OF-21");

        service.executeReleaseConformance("idem-v21-1", "v2.1", "CONTRACT_AND_BUDDY", "dir-1");
        assertThatThrownBy(() -> service.executeReleaseConformance(
                "idem-cap-1", "v2.2", "CONTRACT_AND_BUDDY", "dir-2"))
                .isInstanceOf(ConformanceLimitExceededException.class);
        List<ConformanceRunRecord> runs = service.listConformanceRuns();
        assertThat(runs).hasSize(3);
    }
}
