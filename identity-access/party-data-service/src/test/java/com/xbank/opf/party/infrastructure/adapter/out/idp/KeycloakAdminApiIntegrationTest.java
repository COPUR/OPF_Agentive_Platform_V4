package com.xbank.opf.party.infrastructure.adapter.out.idp;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.xbank.opf.party.domain.model.TppRiskRating;
import com.xbank.opf.party.domain.port.out.IdpClient;
import com.xbank.opf.party.domain.port.out.TppClientProvisioningRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integration tests exercising {@link KeycloakClientProvisioningAdapter} over real loopback HTTP.
 */
class KeycloakAdminApiIntegrationTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void provisionsClientOverHttpUsingMountedTokenFileAndReconciles409ConflictIdempotently(
            @TempDir Path tempDir
    ) throws Exception {
        Path tokenFile = tempDir.resolve("kc-admin-token");
        Files.writeString(tokenFile, "file-secret-token-99\n", StandardCharsets.UTF_8);

        AtomicInteger postCount = new AtomicInteger(0);
        AtomicReference<String> seenAuth = new AtomicReference<>();

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/admin/realms/opf/clients", exchange -> {
            seenAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            String path = exchange.getRequestURI().getPath();
            if ("POST".equals(exchange.getRequestMethod()) && "/admin/realms/opf/clients".equals(path)) {
                int attempt = postCount.incrementAndGet();
                if (attempt == 1) {
                    sendResponse(exchange, 201, "");
                } else {
                    sendResponse(exchange, 409, "{\"errorMessage\":\"Client already exists\"}");
                }
                return;
            }
            if ("GET".equals(exchange.getRequestMethod()) && path.endsWith("/client-secret")) {
                sendResponse(exchange, 200, "{\"value\":\"wire-secret-abc\"}");
                return;
            }
            if ("GET".equals(exchange.getRequestMethod()) && "/admin/realms/opf/clients".equals(path)) {
                sendResponse(exchange, 200, "[{\"id\":\"uuid-live-1\"}]");
                return;
            }
            sendResponse(exchange, 404, "{}");
        });
        server.start();

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        KeycloakClientProvisioningAdapter adapter = KeycloakClientProvisioningAdapter.fromSecretConfig(
                RestClient.builder(),
                baseUrl,
                "opf",
                "",
                tokenFile.toString()
        );

        TppClientProvisioningRequest request = new TppClientProvisioningRequest(
                "tpp-998877665544",
                "Al Tareq TPP",
                "accounts payments",
                TppRiskRating.LOW
        );

        IdpClient first = adapter.provisionClient(request);
        assertThat(seenAuth.get()).isEqualTo("Bearer file-secret-token-99");
        assertThat(first.provider()).isEqualTo("keycloak");
        assertThat(first.clientSecret()).isEqualTo("wire-secret-abc");

        IdpClient retryIdempotent = adapter.provisionClient(request);
        assertThat(retryIdempotent.clientId()).isEqualTo(first.clientId());
        assertThat(retryIdempotent.clientSecret()).isEqualTo("wire-secret-abc");
        assertThat(postCount.get()).isEqualTo(2);
    }

    @Test
    void failsClosedWhenKeycloakReturns401Or503() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/admin/realms/opf/clients", exchange ->
                sendResponse(exchange, 401, "{\"error\":\"HTTP 401 Unauthorized\"}"));
        server.start();

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        KeycloakClientProvisioningAdapter adapter = KeycloakClientProvisioningAdapter.fromSecretConfig(
                RestClient.builder(),
                baseUrl,
                "opf",
                "bad-token",
                ""
        );

        assertThatThrownBy(() -> adapter.provisionClient(
                new TppClientProvisioningRequest("tpp-401", "Bad Token TPP", "accounts", TppRiskRating.LOW)
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Keycloak Admin API");
    }

    private static void sendResponse(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        if (!body.isEmpty()) {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
        }
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
