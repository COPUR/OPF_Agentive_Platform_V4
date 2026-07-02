package com.xbank.opf.party.infrastructure.adapter.out.idp;

import com.xbank.opf.party.domain.port.out.IdpClient;
import com.xbank.opf.party.domain.port.out.IdpClientProvisioningPort;
import com.xbank.opf.party.domain.port.out.TppClientProvisioningRequest;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
@ConditionalOnProperty(name = "opf.idp.provider", havingValue = "keycloak")
public class KeycloakClientProvisioningAdapter implements IdpClientProvisioningPort {
    private final RestClient restClient;
    private final String realm;
    private final Clock clock;

    public KeycloakClientProvisioningAdapter(
            RestClient.Builder restClientBuilder,
            @Value("${opf.keycloak.admin-base-url}") String adminBaseUrl,
            @Value("${opf.keycloak.realm:opf}") String realm,
            @Value("${opf.keycloak.admin-token}") String adminToken
    ) {
        this(
                restClientBuilder
                        .baseUrl(adminBaseUrl)
                        .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .build(),
                realm,
                Clock.systemUTC()
        );
    }

    KeycloakClientProvisioningAdapter(RestClient restClient, String realm, Clock clock) {
        this.restClient = restClient;
        this.realm = realm;
        this.clock = clock;
    }

    @Override
    public IdpClient provisionClient(TppClientProvisioningRequest request) {
        String clientId = clientIdFor(request);
        restClient.post()
                .uri("/admin/realms/{realm}/clients", realm)
                .body(Map.of(
                        "clientId", clientId,
                        "name", request.tppName(),
                        "enabled", true,
                        "protocol", "openid-connect",
                        "publicClient", false,
                        "serviceAccountsEnabled", true,
                        "standardFlowEnabled", false,
                        "directAccessGrantsEnabled", false,
                        "attributes", Map.of(
                                "opf.applicationId", request.applicationId(),
                                "opf.requestedScopes", request.requestedScopes(),
                                "opf.riskRating", request.riskRating().name()
                        )
                ))
                .retrieve()
                .toBodilessEntity();

        String keycloakClientUuid = fetchKeycloakClientUuid(clientId);
        Map<String, Object> secretResponse = restClient.get()
                .uri("/admin/realms/{realm}/clients/{id}/client-secret", realm, keycloakClientUuid)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });
        Object secret = secretResponse == null ? null : secretResponse.get("value");
        if (secret == null || secret.toString().isBlank()) {
            throw new IllegalStateException("Keycloak did not return a client secret for " + clientId);
        }
        return new IdpClient("keycloak", clientId, secret.toString(), clock.instant());
    }

    private String fetchKeycloakClientUuid(String clientId) {
        List<Map<String, Object>> clients = restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/admin/realms/{realm}/clients")
                        .queryParam("clientId", clientId)
                        .build(realm))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });
        if (clients == null || clients.isEmpty() || clients.get(0).get("id") == null) {
            throw new IllegalStateException("Keycloak client was not found after provisioning: " + clientId);
        }
        return clients.get(0).get("id").toString();
    }

    private String clientIdFor(TppClientProvisioningRequest request) {
        String normalizedName = request.tppName().toLowerCase()
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
        String suffix = request.applicationId().replace("tpp-", "");
        if (suffix.length() > 12) {
            suffix = suffix.substring(0, 12);
        }
        return "tpp-" + normalizedName + "-" + suffix;
    }
}
