package com.xbank.opf.party.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.xbank.opf.party.application.port.in.TppProvisioningCommand;
import com.xbank.opf.party.application.port.in.TppProvisioningResult;
import com.xbank.opf.party.domain.model.TppAdmissionStatus;
import com.xbank.opf.party.domain.model.TppReviewerDecision;
import com.xbank.opf.party.domain.model.TppRiskRating;
import com.xbank.opf.party.domain.port.out.IdpClient;
import com.xbank.opf.party.domain.port.out.IdpClientProvisioningPort;
import com.xbank.opf.party.domain.port.out.TppClientProvisioningRequest;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTppApplicationRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class TppProvisioningServiceTest {
    private static final Instant NOW = Instant.parse("2026-07-02T09:00:00Z");

    @Test
    void provisionsLowRiskTppAndCapturesEvidenceAndAuditTrail() {
        InMemoryTppApplicationRepository repository = new InMemoryTppApplicationRepository();
        RecordingIdpClientProvisioningPort idp = new RecordingIdpClientProvisioningPort();
        TppProvisioningService service = service(repository, idp);

        TppProvisioningResult result = service.provisionTpp(new TppProvisioningCommand(
                "Nebras Pay",
                "accounts balances",
                18.0d,
                null,
                null,
                List.of(new TppProvisioningCommand.EvidenceItem("TRADE_LICENSE", "doc://license-123"))
        ));

        assertThat(result.credentialsIssued()).isTrue();
        assertThat(result.application().status()).isEqualTo(TppAdmissionStatus.PROVISIONED);
        assertThat(result.application().riskRating()).isEqualTo(TppRiskRating.LOW);
        assertThat(result.application().evidence()).hasSize(1);
        assertThat(result.application().auditTrail())
                .extracting("eventType")
                .contains("ADMISSION_SUBMITTED", "RISK_EVALUATED", "EVIDENCE_CAPTURED", "IDP_CLIENT_PROVISIONED");
        assertThat(idp.calls).isEqualTo(1);
        assertThat(repository.findById(result.application().applicationId()))
                .get()
                .extracting("status")
                .isEqualTo(TppAdmissionStatus.PROVISIONED);
    }

    @Test
    void holdsHighRiskTppForReviewWithoutProvisioningCredentials() {
        RecordingIdpClientProvisioningPort idp = new RecordingIdpClientProvisioningPort();
        TppProvisioningService service = service(new InMemoryTppApplicationRepository(), idp);

        TppProvisioningResult result = service.provisionTpp(new TppProvisioningCommand(
                "High Risk Aggregator",
                "accounts transactions payments",
                91.0d,
                null,
                null,
                List.of()
        ));

        assertThat(result.credentialsIssued()).isFalse();
        assertThat(result.application().status()).isEqualTo(TppAdmissionStatus.REQUIRES_REVIEW);
        assertThat(result.application().riskRating()).isEqualTo(TppRiskRating.HIGH);
        assertThat(idp.calls).isZero();
    }

    @Test
    void provisionsHighRiskTppWhenReviewerApproves() {
        RecordingIdpClientProvisioningPort idp = new RecordingIdpClientProvisioningPort();
        TppProvisioningService service = service(new InMemoryTppApplicationRepository(), idp);

        TppProvisioningResult result = service.provisionTpp(new TppProvisioningCommand(
                "Reviewed Aggregator",
                "accounts transactions",
                82.0d,
                "risk.officer@xbank.test",
                "approved",
                List.of(new TppProvisioningCommand.EvidenceItem("REVIEW_NOTE", "cab://approval-77"))
        ));

        assertThat(result.credentialsIssued()).isTrue();
        assertThat(result.application().status()).isEqualTo(TppAdmissionStatus.PROVISIONED);
        assertThat(result.application().reviewerDecision()).isEqualTo(TppReviewerDecision.APPROVED);
        assertThat(result.application().reviewer()).isEqualTo("risk.officer@xbank.test");
        assertThat(idp.calls).isEqualTo(1);
    }

    @Test
    void recordsReviewerRejectionWithoutProvisioningCredentials() {
        RecordingIdpClientProvisioningPort idp = new RecordingIdpClientProvisioningPort();
        TppProvisioningService service = service(new InMemoryTppApplicationRepository(), idp);

        TppProvisioningResult result = service.provisionTpp(new TppProvisioningCommand(
                "Rejected Aggregator",
                "accounts",
                55.0d,
                "risk.officer@xbank.test",
                "rejected",
                List.of(new TppProvisioningCommand.EvidenceItem("DUE_DILIGENCE", "case://dd-22"))
        ));

        assertThat(result.credentialsIssued()).isFalse();
        assertThat(result.application().status()).isEqualTo(TppAdmissionStatus.REJECTED);
        assertThat(result.application().reviewerDecision()).isEqualTo(TppReviewerDecision.REJECTED);
        assertThat(idp.calls).isZero();
    }

    private TppProvisioningService service(
            InMemoryTppApplicationRepository repository,
            RecordingIdpClientProvisioningPort idp
    ) {
        return new TppProvisioningService(
                repository,
                idp,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    private static final class RecordingIdpClientProvisioningPort implements IdpClientProvisioningPort {
        private int calls;

        @Override
        public IdpClient provisionClient(TppClientProvisioningRequest request) {
            calls++;
            return new IdpClient(
                    "test-idp",
                    "client-" + request.applicationId(),
                    "secret-" + request.applicationId(),
                    NOW.plus(Duration.ofSeconds(calls))
            );
        }
    }
}
