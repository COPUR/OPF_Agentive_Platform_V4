package com.xbank.opf.party.infrastructure.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.domain.model.ConsentNotFoundException;
import com.xbank.opf.party.infrastructure.adapter.in.web.ConsentController.ConsentCreateRequest;
import com.xbank.opf.party.infrastructure.adapter.in.web.ConsentController.ConsentResponse;
import com.xbank.opf.party.infrastructure.adapter.in.web.ConsentController.ErrorResponse;
import com.xbank.opf.party.infrastructure.adapter.in.web.ConsentController.ScopeValidationRequest;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class ConsentControllerTest {
    @Test
    void managesConsentLifecycleThroughApiResponses() {
        ConsentController controller = controller();

        ResponseEntity<ConsentResponse> createdResponse =
                controller.generateConsent(new ConsentCreateRequest("accounts balances", 5L));
        ConsentResponse created = createdResponse.getBody();

        assertThat(createdResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created).isNotNull();
        assertThat(created.status()).isEqualTo("AwaitingAuthorisation");
        assertThat(created.scope()).isEqualTo("accounts balances");
        assertThat(created.requiresReauthentication()).isTrue();

        ConsentResponse authorised = controller.authorizeConsent(created.consentId());
        ConsentResponse validated = controller.validateConsent(
                created.consentId(),
                new ScopeValidationRequest("accounts")
        );
        ConsentResponse revoked = controller.revokeConsent(created.consentId());

        assertThat(authorised.status()).isEqualTo("Authorised");
        assertThat(validated.status()).isEqualTo("Authorised");
        assertThat(revoked.status()).isEqualTo("Revoked");
        assertThat(revoked.requiresReauthentication()).isTrue();
    }

    @Test
    void mapsMissingConsentToNotFoundError() {
        ConsentController controller = controller();

        ErrorResponse response = controller.handleNotFound(new ConsentNotFoundException("missing"));

        assertThat(response.code()).isEqualTo("CONSENT_NOT_FOUND");
        assertThat(response.message()).contains("missing");
    }

    private ConsentController controller() {
        return new ConsentController(new ConsentManagementService(new InMemoryConsentRepository(), 15));
    }
}
