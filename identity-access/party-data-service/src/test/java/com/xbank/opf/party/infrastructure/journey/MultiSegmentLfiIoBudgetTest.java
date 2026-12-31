package com.xbank.opf.party.infrastructure.journey;

import static org.assertj.core.api.Assertions.assertThat;

import com.xbank.opf.party.application.service.MultiSegmentLfiService;
import com.xbank.opf.party.domain.model.LfiCustomerSegment;
import com.xbank.opf.party.domain.model.LfiSegmentTenant;
import com.xbank.opf.party.domain.model.SegmentBoundConsent;
import com.xbank.opf.party.domain.model.SegmentedAccountsQueryResult;
import com.xbank.opf.party.domain.model.SegmentedBankAccount;
import com.xbank.opf.party.domain.model.TenantDiscoveryResult;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryMultiSegmentLfiAdapter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OPF-76")})
class MultiSegmentLfiIoBudgetTest {

    @Test
    void multiTenantDiscoveryAndSegmentedAccountQueriesExecuteSingleLookupWithoutNPlusOneUnderLoad() {
        Instant now = Instant.parse("2026-12-31T19:00:00Z");
        InMemoryMultiSegmentLfiAdapter adapter = new InMemoryMultiSegmentLfiAdapter();
        MultiSegmentLfiService service = new MultiSegmentLfiService(
                adapter, 5, 200, 5000, 5000, 50, 30L, true, Clock.fixed(now, ZoneOffset.UTC)
        );

        for (LfiCustomerSegment seg : LfiCustomerSegment.values()) {
            String slug = seg.name().toLowerCase();
            String base = "https://" + slug + ".hub.xbank.ae/v2.1";
            service.registerSegmentTenant(
                    "idem-io-" + slug,
                    new LfiSegmentTenant(
                            "ten-io-" + slug, "XBANKIO", seg, base, base + "/cop", base + "/accounts", true, now
                    )
            );
        }

        for (int i = 0; i < 300; i++) {
            LfiCustomerSegment seg = LfiCustomerSegment.values()[i % 3];
            String slug = seg.name().toLowerCase();
            String iban = String.format("AE9903300000%011d", i);
            service.registerSegmentedAccount(new SegmentedBankAccount(
                    "acc-io-" + i, iban, "XBANKIO", "ten-io-" + slug, seg, "psu-io-" + (i % 20), "Holder " + i, "AED"
            ));
        }

        SegmentBoundConsent corpConsent = service.createSegmentConsent(
                "idem-io-cns", "XBANKIO", LfiCustomerSegment.CORPORATE, "psu-io-2", "tpp-io-1"
        );

        long readsBefore = adapter.totalHotPathReads();
        long startNanos = System.nanoTime();
        for (int i = 0; i < 300; i++) {
            String iban = String.format("AE9903300000%011d", i);
            TenantDiscoveryResult disc = service.discoverAccountTenant("XBANKIO", iban, Optional.empty());
            assertThat(disc.hotPathQueryCount()).isEqualTo(1);
        }
        SegmentedAccountsQueryResult accs = service.queryAuthorisedSegmentAccounts(
                corpConsent.consentId(), "tpp-io-1", Optional.empty()
        );
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        long totalReads = adapter.totalHotPathReads() - readsBefore;

        // 300 multi-tenant discoveries across 3 tenants + 1 account query = 301 reads (1 per call, zero N+1!)
        assertThat(totalReads).isEqualTo(301L);
        assertThat(accs.accounts()).isNotEmpty().allMatch(a -> a.segment() == LfiCustomerSegment.CORPORATE);
        assertThat(elapsedMs).isLessThanOrEqualTo(300L);
    }

    @Test
    void multiSegmentSliceContainsNoFilesystemScansOrRawConsoleCalls() throws IOException {
        Path svc = Path.of("src/main/java/com/xbank/opf/party/application/service/MultiSegmentLfiService.java");
        Path adapter = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/out/persistence/InMemoryMultiSegmentLfiAdapter.java");
        Path ctrl = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/MultiSegmentLfiController.java");
        for (Path p : new Path[]{svc, adapter, ctrl}) {
            String src = Files.readString(p);
            assertThat(src).doesNotContain("Files.walk", "Files.list", "java.io.File", "System.out", "System.err");
        }
    }
}
