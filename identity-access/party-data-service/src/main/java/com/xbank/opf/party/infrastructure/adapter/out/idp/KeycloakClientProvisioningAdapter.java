package com.xbank.opf.party.infrastructure.adapter.out.idp;

import com.xbank.opf.party.domain.port.out.IdpClient;
import com.xbank.opf.party.domain.port.out.IdpClientProvisioningPort;
import com.xbank.opf.party.domain.port.out.TppClientProvisioningRequest;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Component
@ConditionalOnProperty(name = "opf.idp.provider", havingValue = "keycloak")
public class KeycloakClientProvisioningAdapter implements IdpClientProvisioningPort {
    private final RestClient restClient;
    private final String realm;
    private final Clock clock;

    @Autowired
    public KeycloakClientProvisioningAdapter(
            RestClient.Builder restClientBuilder,
            PartyModuleProperties properties
    ) {
        this(
                restClientBuilder,
                properties.getKeycloak().getAdminBaseUrl(),
                properties.getKeycloak().getRealm(),
                properties.getKeycloak().getAdminToken(),
                properties.getKeycloak().getAdminTokenFile()
        );
    }

    public KeycloakClientProvisioningAdapter(
            RestClient.Builder restClientBuilder,
            String adminBaseUrl,
            String realm,
            String adminToken
    ) {
        this(restClientBuilder, adminBaseUrl, realm, adminToken, "");
    }

    public KeycloakClientProvisioningAdapter(
            RestClient.Builder restClientBuilder,
            String adminBaseUrl,
            String realm,
            String adminToken,
            String adminTokenFile
    ) {
        this(
                restClientBuilder
                        .baseUrl(adminBaseUrl)
                        .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + resolveAdminToken(adminToken, adminTokenFile))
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

    /**
     * Builds an adapter resolving the Keycloak Admin API token from either inline config or a mounted secret file.
     */
    public static KeycloakClientProvisioningAdapter fromSecretConfig(
            RestClient.Builder restClientBuilder,
            String adminBaseUrl,
            String realm,
            String adminToken,
            String adminTokenFile
    ) {
        return new KeycloakClientProvisioningAdapter(
                restClientBuilder,
                adminBaseUrl,
                realm,
                adminToken,
                adminTokenFile
        );
    }

    @Override
    public IdpClient provisionClient(TppClientProvisioningRequest request) {
        String clientId = clientIdFor(request);
        createClientIfAbsent(clientId, request);

        String keycloakClientUuid = fetchKeycloakClientUuid(clientId);
        Map<String, Object> secretResponse;
        try {
            secretResponse = restClient.get()
                    .uri("/admin/realms/{realm}/clients/{id}/client-secret", realm, keycloakClientUuid)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
        } catch (RestClientException ex) {
            throw new IllegalStateException(
                    "Keycloak Admin API failed retrieving client secret for " + clientId + ": " + ex.getMessage(),
                    ex
            );
        }
        Object secret = secretResponse == null ? null : secretResponse.get("value");
        if (secret == null || secret.toString().isBlank()) {
            throw new IllegalStateException("Keycloak did not return a client secret for " + clientId);
        }
        return new IdpClient("keycloak", clientId, secret.toString(), clock.instant());
    }

    private void createClientIfAbsent(String clientId, TppClientProvisioningRequest request) {
        try {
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
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.CONFLICT.value()) {
                return;
            }
            throw new IllegalStateException(
                    "Keycloak Admin API rejected provisioning for " + clientId + " with HTTP " + ex.getStatusCode().value(),
                    ex
            );
        } catch (RestClientException ex) {
            throw new IllegalStateException(
                    "Keycloak Admin API communication error for " + clientId + ": " + ex.getMessage(),
                    ex
            );
        }
    }

    private String fetchKeycloakClientUuid(String clientId) {
        List<Map<String, Object>> clients;
        try {
            clients = restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/admin/realms/{realm}/clients")
                            .queryParam("clientId", clientId)
                            .build(realm))
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
        } catch (RestClientException ex) {
            throw new IllegalStateException(
                    "Keycloak Admin API lookup failed for " + clientId + ": " + ex.getMessage(),
                    ex
            );
        }
        if (clients == null || clients.isEmpty() || clients.get(0).get("id") == null) {
            throw new IllegalStateException("Keycloak client was not found after provisioning: " + clientId);
        }
        return clients.get(0).get("id").toString();
    }

    private static String resolveAdminToken(String adminToken, String adminTokenFile) {
        if (adminToken != null && !adminToken.isBlank()) {
            return adminToken.trim();
        }
        if (adminTokenFile != null && !adminTokenFile.isBlank()) {
            try {
                String fileToken = Files.readString(Path.of(adminTokenFile.trim()), StandardCharsets.UTF_8).trim();
                if (!fileToken.isBlank()) {
                    return fileToken;
                }
            } catch (IOException ex) {
                throw new IllegalStateException("Failed to read Keycloak admin token file: " + adminTokenFile, ex);
            }
        }
        throw new IllegalStateException("Keycloak Admin API token is missing");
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
