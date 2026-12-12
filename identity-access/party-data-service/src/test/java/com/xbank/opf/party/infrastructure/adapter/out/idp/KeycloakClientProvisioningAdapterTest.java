package com.xbank.opf.party.infrastructure.adapter.out.idp;

import com.xbank.opf.party.domain.model.TppRiskRating;
import com.xbank.opf.party.domain.port.out.IdpClient;
import com.xbank.opf.party.domain.port.out.TppClientProvisioningRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class KeycloakClientProvisioningAdapterTest {

    @Test
    void provisionsKeycloakClientAndFetchesGeneratedSecret() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        String expectedClientId = "tpp-nebras-pay-1234567890ab";

        server.expect(requestTo("https://keycloak.internal.xbank.test/admin/realms/opf/clients"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer admin-token-1"))
                .andExpect(jsonPath("$.clientId").value(expectedClientId))
                .andExpect(jsonPath("$.serviceAccountsEnabled").value(true))
                .andRespond(withSuccess());

        server.expect(requestTo("https://keycloak.internal.xbank.test/admin/realms/opf/clients?clientId=" + expectedClientId))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer admin-token-1"))
                .andRespond(withSuccess("[{\"id\":\"kc-uuid-99\"}]", MediaType.APPLICATION_JSON));

        server.expect(requestTo("https://keycloak.internal.xbank.test/admin/realms/opf/clients/kc-uuid-99/client-secret"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer admin-token-1"))
                .andRespond(withSuccess("{\"value\":\"kc-secret-xyz\"}", MediaType.APPLICATION_JSON));

        KeycloakClientProvisioningAdapter adapter = new KeycloakClientProvisioningAdapter(
                builder,
                "https://keycloak.internal.xbank.test",
                "opf",
                "admin-token-1"
        );

        IdpClient provisioned = adapter.provisionClient(new TppClientProvisioningRequest(
                "tpp-1234567890abcdef",
                "  Nebras Pay! ",
                "accounts balances",
                TppRiskRating.LOW
        ));

        assertThat(provisioned.provider()).isEqualTo("keycloak");
        assertThat(provisioned.clientId()).isEqualTo(expectedClientId);
        assertThat(provisioned.clientSecret()).isEqualTo("kc-secret-xyz");
        assertThat(provisioned.issuedAt()).isNotNull();
        server.verify();
    }

    @Test
    void failsClosedWhenProvisionedClientCannotBeFoundOrSecretIsMissing() {
        RestClient.Builder missingClientBuilder = RestClient.builder();
        MockRestServiceServer missingClientServer = MockRestServiceServer.bindTo(missingClientBuilder).build();

        missingClientServer.expect(requestTo("https://keycloak.internal.xbank.test/admin/realms/opf/clients"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess());
        missingClientServer.expect(requestTo("https://keycloak.internal.xbank.test/admin/realms/opf/clients?clientId=tpp-acme-111"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        KeycloakClientProvisioningAdapter missingClientAdapter = new KeycloakClientProvisioningAdapter(
                missingClientBuilder,
                "https://keycloak.internal.xbank.test",
                "opf",
                "admin-token"
        );

        assertThatThrownBy(() -> missingClientAdapter.provisionClient(
                new TppClientProvisioningRequest("tpp-111", "Acme", "accounts", TppRiskRating.MEDIUM)
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("was not found after provisioning");
        missingClientServer.verify();

        RestClient.Builder blankSecretBuilder = RestClient.builder();
        MockRestServiceServer blankSecretServer = MockRestServiceServer.bindTo(blankSecretBuilder).build();

        blankSecretServer.expect(requestTo("https://keycloak.internal.xbank.test/admin/realms/opf/clients"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess());
        blankSecretServer.expect(requestTo("https://keycloak.internal.xbank.test/admin/realms/opf/clients?clientId=tpp-acme-222"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[{\"id\":\"kc-222\"}]", MediaType.APPLICATION_JSON));
        blankSecretServer.expect(requestTo("https://keycloak.internal.xbank.test/admin/realms/opf/clients/kc-222/client-secret"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"value\":\"  \"}", MediaType.APPLICATION_JSON));

        KeycloakClientProvisioningAdapter blankSecretAdapter = new KeycloakClientProvisioningAdapter(
                blankSecretBuilder,
                "https://keycloak.internal.xbank.test",
                "opf",
                "admin-token"
        );

        assertThatThrownBy(() -> blankSecretAdapter.provisionClient(
                new TppClientProvisioningRequest("tpp-222", "Acme", "accounts", TppRiskRating.HIGH)
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("did not return a client secret");
        blankSecretServer.verify();
    }
}
