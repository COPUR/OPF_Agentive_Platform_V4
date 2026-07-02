package com.xbank.opf.party.infrastructure.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.xbank.opf.party.application.service.TppProvisioningService;
import com.xbank.opf.party.infrastructure.adapter.in.web.TppProvisioningController.EvidenceItemRequest;
import com.xbank.opf.party.infrastructure.adapter.in.web.TppProvisioningController.TppProvisioningRequest;
import com.xbank.opf.party.infrastructure.adapter.in.web.TppProvisioningController.TppProvisioningResponse;
import com.xbank.opf.party.infrastructure.adapter.out.idp.LocalIdpClientProvisioningAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTppApplicationRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class TppProvisioningControllerTest {
    @Test
    void returnsCreatedCredentialsForApprovedProvisioningRequest() {
        TppProvisioningController controller = controller();

        ResponseEntity<TppProvisioningResponse> response = controller.provisionOAuthClient(
                new TppProvisioningRequest(
                        "Nebras Pay",
                        "accounts balances",
                        22.0d,
                        null,
                        null,
                        List.of(new EvidenceItemRequest("TRADE_LICENSE", "doc://license-123"))
                )
        );

        TppProvisioningResponse body = response.getBody();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(body).isNotNull();
        assertThat(body.admissionStatus()).isEqualTo("PROVISIONED");
        assertThat(body.status()).isEqualTo("PROVISIONED");
        assertThat(body.clientId()).startsWith("tpp-nebras-pay-");
        assertThat(body.clientSecret()).isNotBlank();
        assertThat(body.evidenceCount()).isEqualTo(1);
        assertThat(body.auditEventCount()).isGreaterThanOrEqualTo(5);
    }

    @Test
    void returnsAcceptedWhenAdmissionRequiresReview() {
        TppProvisioningController controller = controller();

        ResponseEntity<TppProvisioningResponse> response = controller.provisionOAuthClient(
                new TppProvisioningRequest(
                        "High Risk Aggregator",
                        "accounts payments",
                        90.0d,
                        null,
                        null,
                        List.of()
                )
        );

        TppProvisioningResponse body = response.getBody();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(body).isNotNull();
        assertThat(body.admissionStatus()).isEqualTo("REQUIRES_REVIEW");
        assertThat(body.clientId()).isNull();
        assertThat(body.clientSecret()).isNull();
    }

    private TppProvisioningController controller() {
        return new TppProvisioningController(new TppProvisioningService(
                new InMemoryTppApplicationRepository(),
                new LocalIdpClientProvisioningAdapter()
        ));
    }
}
