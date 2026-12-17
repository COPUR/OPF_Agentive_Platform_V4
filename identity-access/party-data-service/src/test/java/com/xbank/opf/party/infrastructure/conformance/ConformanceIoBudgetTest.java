package com.xbank.opf.party.infrastructure.conformance;

import com.xbank.opf.party.application.service.ConformanceReleaseService;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConformanceRepositoryAdapter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("conformance"), @Tag("OPF-31")})
class ConformanceIoBudgetTest {

    @Test
    void conformanceRunQueriesRemainBoundedAndFast() {
        InMemoryConformanceRepositoryAdapter repo = new InMemoryConformanceRepositoryAdapter();
        ConformanceReleaseService service = new ConformanceReleaseService(repo, 2, true);
        service.executeReleaseConformance("idem-b-1", "R2", "CONTRACT_AND_BUDDY", "dir-1");
        service.executeReleaseConformance("idem-b-2", "v2.1", "CONTRACT_AND_BUDDY", "dir-1");

        long startMs = System.currentTimeMillis();
        assertThat(service.listConformanceRuns()).hasSize(2);
        long elapsedMs = System.currentTimeMillis() - startMs;
        assertThat(elapsedMs).isLessThanOrEqualTo(250L);
    }

    @Test
    void conformanceServiceAndControllerHaveNoUnboundedFilesystemScans() throws IOException {
        Path svc = Path.of("src/main/java/com/xbank/opf/party/application/service/ConformanceReleaseService.java");
        Path ctrl = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/Of24ConformanceController.java");
        assertThat(Files.readString(svc)).doesNotContain("Files.walk", "Files.list", "java.io.File");
        assertThat(Files.readString(ctrl)).doesNotContain("Files.walk", "Files.list", "java.io.File");
    }
}
