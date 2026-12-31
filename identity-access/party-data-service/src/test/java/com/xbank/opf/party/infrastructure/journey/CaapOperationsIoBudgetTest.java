package com.xbank.opf.party.infrastructure.journey;

import static org.assertj.core.api.Assertions.assertThat;

import com.xbank.opf.party.application.service.OzoneConnectCaapService;
import com.xbank.opf.party.domain.model.CaapCustomerHolding;
import com.xbank.opf.party.domain.model.CaapRegistration;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryCaapRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.security.AesGcmCaapPiiCipherAdapter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

@Tags({@Tag("mvp3"), @Tag("OPF-70")})
class CaapOperationsIoBudgetTest {

    @Test
    void customerHoldingsListingRemainsBoundedByConfiguredMaxItemsAndLatencyBudget() {
        InMemoryConsentRepository consentRepo = new InMemoryConsentRepository();
        InMemoryCaapRepositoryAdapter caapRepo = new InMemoryCaapRepositoryAdapter();
        AesGcmCaapPiiCipherAdapter cipher = new AesGcmCaapPiiCipherAdapter();
        OzoneConnectCaapService boundedService = new OzoneConnectCaapService(
                consentRepo, caapRepo, cipher, 5, 300L, true);

        CaapRegistration reg = boundedService.initialiseRegistration("idem-io-1", "cust-io", "lfi-1", "UAE_PASS");
        boundedService.completeRegistration("idem-io-c1", reg.registrationId(), "uaepass-io");

        for (int i = 0; i < 20; i++) {
            caapRepo.saveHolding(new CaapCustomerHolding(
                    "acc-io-" + i, "cust-io", "ACCOUNT", "Account " + i, "AED", "ACTIVE"));
        }

        long startMs = System.currentTimeMillis();
        assertThat(boundedService.listCustomerHoldings("cust-io", 100)).hasSize(5);
        assertThat(boundedService.listCustomerHoldings("cust-io", 3)).hasSize(3);
        long elapsedMs = System.currentTimeMillis() - startMs;
        assertThat(elapsedMs).isLessThanOrEqualTo(250L);
    }

    @Test
    void caapServiceAndControllerHaveNoFilesystemScansOnRequestPaths() throws IOException {
        Path svc = Path.of("src/main/java/com/xbank/opf/party/application/service/OzoneConnectCaapService.java");
        Path ctrl = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/OzoneConnectCaapController.java");
        assertThat(Files.readString(svc)).doesNotContain("Files.walk", "Files.list", "java.io.File");
        assertThat(Files.readString(ctrl)).doesNotContain("Files.walk", "Files.list", "java.io.File");
    }
}
