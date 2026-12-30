package com.xbank.opf.party.infrastructure.journey;

import com.xbank.opf.party.application.service.TrustFrameworkDcrService;
import com.xbank.opf.party.domain.model.TrustFrameworkParticipant;
import com.xbank.opf.party.domain.model.TrustFrameworkRole;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTrustFrameworkRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.security.DryRunSoftwareStatementVerifierAdapter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OF-04")})
class TrustFrameworkIoBudgetTest {

    @Test
    void directoryAndOutboxQueriesRemainBoundedByConfiguredMaxItemsAndLatencyBudget() {
        InMemoryTrustFrameworkRepositoryAdapter repo = new InMemoryTrustFrameworkRepositoryAdapter();
        DryRunSoftwareStatementVerifierAdapter verifier = new DryRunSoftwareStatementVerifierAdapter();
        TrustFrameworkDcrService boundedService = new TrustFrameworkDcrService(repo, verifier, 2, true);

        TrustFrameworkParticipant p1 = boundedService.registerParticipant(
                "Org 1", "AE-ADGM", "dir-1", Set.of(TrustFrameworkRole.BDSP), "https://o1.example/jwks.json");
        TrustFrameworkParticipant p2 = boundedService.registerParticipant(
                "Org 2", "AE-ADGM", "dir-2", Set.of(TrustFrameworkRole.BSIP), "https://o2.example/jwks.json");
        TrustFrameworkParticipant p3 = boundedService.registerParticipant(
                "Org 3", "AE-DIFC", "dir-3", Set.of(TrustFrameworkRole.INSURANCE), "https://o3.example/jwks.json");

        boundedService.registerDynamicClient("idem-1", "ssa-v1:" + p1.participantId() + ":sw-1:BDSP:VALID",
                "C1", Set.of(TrustFrameworkRole.BDSP), Set.of("accounts:read"), List.of("https://o1.example/cb"), "t1");
        boundedService.registerDynamicClient("idem-2", "ssa-v1:" + p2.participantId() + ":sw-2:BSIP:VALID",
                "C2", Set.of(TrustFrameworkRole.BSIP), Set.of("payments:write"), List.of("https://o2.example/cb"), "t2");
        boundedService.registerDynamicClient("idem-3", "ssa-v1:" + p3.participantId() + ":sw-3:INSURANCE:VALID",
                "C3", Set.of(TrustFrameworkRole.INSURANCE), Set.of("insurance:read"), List.of("https://o3.example/cb"), "t3");

        long startMs = System.currentTimeMillis();
        assertThat(boundedService.listDirectoryParticipants()).hasSize(2);
        assertThat(boundedService.listOutboxEvents()).hasSize(2);
        long elapsedMs = System.currentTimeMillis() - startMs;
        assertThat(elapsedMs).isLessThanOrEqualTo(250L);
    }

    @Test
    void trustFrameworkServiceAndControllerHaveNoUnboundedFilesystemScans() throws IOException {
        Path svc = Path.of("src/main/java/com/xbank/opf/party/application/service/TrustFrameworkDcrService.java");
        Path ctrl = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/TrustFrameworkDcrController.java");
        assertThat(Files.readString(svc)).doesNotContain("Files.walk", "Files.list", "java.io.File");
        assertThat(Files.readString(ctrl)).doesNotContain("Files.walk", "Files.list", "java.io.File");
    }
}
