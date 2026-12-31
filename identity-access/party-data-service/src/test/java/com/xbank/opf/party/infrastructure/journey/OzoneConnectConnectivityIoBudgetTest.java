package com.xbank.opf.party.infrastructure.journey;

import static org.assertj.core.api.Assertions.assertThat;

import com.xbank.opf.party.application.service.OzoneConnectConnectivityService;
import com.xbank.opf.party.domain.model.PresentedCertificateMetadata;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

@Tags({@Tag("mvp3"), @Tag("OPF-72")})
class OzoneConnectConnectivityIoBudgetTest {

    @Test
    void connectivityEndpointsStayWithinConfiguredResponseTimePolicyWithZeroExternalIo() {
        long policyMs = 250L;
        OzoneConnectConnectivityService service = new OzoneConnectConnectivityService("party-data-service", policyMs, true);
        PresentedCertificateMetadata cert = new PresentedCertificateMetadata(
                "io-budget-x5t-s256-thumbprint-00000000000000000000",
                "X-Client-Cert-Thumbprint",
                "kong-mtls-gateway",
                "CN=api-hub",
                "CN=Nebras CA",
                "1001",
                Instant.now().minusSeconds(60),
                Instant.now().plusSeconds(60)
        );

        long startMs = System.currentTimeMillis();
        for (int i = 0; i < 50; i++) {
            assertThat(service.hello().status()).isEqualTo("UP");
            assertThat(service.helloMtls(cert).mtlsVerified()).isTrue();
            assertThat(service.echoCertificate(cert).verified()).isTrue();
        }
        long elapsedMs = System.currentTimeMillis() - startMs;
        assertThat(elapsedMs).isLessThanOrEqualTo(policyMs);
    }

    @Test
    void connectivityServiceAndControllerHaveNoFilesystemScansOrLoopsOnRequestPaths() throws IOException {
        Path svc = Path.of("src/main/java/com/xbank/opf/party/application/service/OzoneConnectConnectivityService.java");
        Path ctrl = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/OzoneConnectConnectivityController.java");
        assertThat(Files.readString(svc)).doesNotContain("Files.walk", "Files.list", "java.io.File");
        assertThat(Files.readString(ctrl)).doesNotContain("Files.walk", "Files.list", "java.io.File");
    }
}
