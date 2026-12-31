package com.xbank.opf.party.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.xbank.opf.party.domain.model.LfiCustomerSegment;
import com.xbank.opf.party.domain.model.LfiSegmentTenant;
import com.xbank.opf.party.domain.model.MultiSegmentLfiException;
import com.xbank.opf.party.domain.model.SegmentBoundConsent;
import com.xbank.opf.party.domain.model.SegmentedBankAccount;
import com.xbank.opf.party.domain.model.TenantDiscoveryResult;
import com.xbank.opf.party.domain.model.TenantDiscoveryStrategy;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryMultiSegmentLfiAdapter;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OPF-76")})
class MultiSegmentLfiServiceTest {

    private static final Instant FIXED_TIME = Instant.parse("2026-12-31T19:15:00Z");

    @Test
    void handlesWrongHintFallbackTppMismatchExpiredConsentIdempotencyConflictAndKillSwitch() {
        InMemoryMultiSegmentLfiAdapter adapter = new InMemoryMultiSegmentLfiAdapter();
        MultiSegmentLfiService service = new MultiSegmentLfiService(
                adapter, 5, 100, 1000, 1000, 50, 30L, true, Clock.fixed(FIXED_TIME, ZoneOffset.UTC)
        );

        LfiSegmentTenant retail = new LfiSegmentTenant(
                "ten-ret", "ADCB01", LfiCustomerSegment.RETAIL,
                "https://retail.hub.adcb.ae/v2.1",
                "https://retail.hub.adcb.ae/v2.1/cop",
                "https://retail.hub.adcb.ae/v2.1/accounts",
                true, FIXED_TIME
        );
        LfiSegmentTenant sme = new LfiSegmentTenant(
                "ten-sme", "ADCB01", LfiCustomerSegment.SME,
                "https://sme.hub.adcb.ae/v2.1",
                "https://sme.hub.adcb.ae/v2.1/cop",
                "https://sme.hub.adcb.ae/v2.1/accounts",
                true, FIXED_TIME
        );
        service.registerSegmentTenant("idem-t1", retail);
        service.registerSegmentTenant("idem-t2", sme);

        // Idempotency conflict on tenant registration -> 409
        assertThatThrownBy(() -> service.registerSegmentTenant("idem-t1", sme))
                .isInstanceOf(MultiSegmentLfiException.class)
                .extracting("httpStatus")
                .isEqualTo(409);

        service.registerSegmentedAccount(new SegmentedBankAccount(
                "acc-sme-9", "AE770330000099999999999", "ADCB01", "ten-sme",
                LfiCustomerSegment.SME, "psu-sme-9", "Falcon Trading LLC", "AED"
        ));

        // Wrong segment hint RETAIL falls back across tenants in 1 bulk query to select SME!
        TenantDiscoveryResult fallbackFromWrongHint = service.discoverAccountTenant(
                "ADCB01", "AE770330000099999999999", Optional.of(LfiCustomerSegment.RETAIL)
        );
        assertThat(fallbackFromWrongHint.strategy()).isEqualTo(TenantDiscoveryStrategy.MULTI_TENANT_FALLBACK_SCAN);
        assertThat(fallbackFromWrongHint.selectedTenant().tenantId()).isEqualTo("ten-sme");
        assertThat(fallbackFromWrongHint.triedTenants()).containsExactly("ten-ret", "ten-sme");

        // Unknown IBAN across all tenants -> 404
        assertThatThrownBy(() -> service.discoverAccountTenant("ADCB01", "AE000330000000000000000", Optional.empty()))
                .isInstanceOf(MultiSegmentLfiException.class)
                .extracting("httpStatus")
                .isEqualTo(404);

        // Unknown LFI -> 404
        assertThatThrownBy(() -> service.discoverAccountTenant("UNKNOWNLFI", "AE770330000099999999999", Optional.empty()))
                .isInstanceOf(MultiSegmentLfiException.class)
                .extracting("httpStatus")
                .isEqualTo(404);

        // Segment consent TPP mismatch -> 403
        SegmentBoundConsent smeConsent = service.createSegmentConsent(
                "idem-c1", "ADCB01", LfiCustomerSegment.SME, "psu-sme-9", "tpp-owner"
        );
        // Idempotent consent replay returns identical consent
        assertThat(service.createSegmentConsent("idem-c1", "ADCB01", LfiCustomerSegment.SME, "psu-sme-9", "tpp-owner"))
                .isEqualTo(smeConsent);

        assertThatThrownBy(() -> service.queryAuthorisedSegmentAccounts(smeConsent.consentId(), "tpp-intruder", Optional.empty()))
                .isInstanceOf(MultiSegmentLfiException.class)
                .extracting("httpStatus")
                .isEqualTo(403);

        // Expired consent -> 403
        MultiSegmentLfiService futureClockService = new MultiSegmentLfiService(
                adapter, 5, 100, 1000, 1000, 50, 30L, true,
                Clock.fixed(FIXED_TIME.plusSeconds(3600), ZoneOffset.UTC)
        );
        assertThatThrownBy(() -> futureClockService.queryAuthorisedSegmentAccounts(smeConsent.consentId(), "tpp-owner", Optional.empty()))
                .isInstanceOf(MultiSegmentLfiException.class)
                .extracting("httpStatus")
                .isEqualTo(403);

        // Disabled kill switch -> 503
        MultiSegmentLfiService disabled = new MultiSegmentLfiService(
                adapter, 5, 100, 1000, 1000, 50, 30L, false, Clock.fixed(FIXED_TIME, ZoneOffset.UTC)
        );
        assertThatThrownBy(() -> disabled.discoverAccountTenant("ADCB01", "AE770330000099999999999", Optional.empty()))
                .isInstanceOf(MultiSegmentLfiException.class)
                .extracting("httpStatus")
                .isEqualTo(503);

        // Validation guards
        assertThatThrownBy(() -> LfiCustomerSegment.parse("PRIVATE_WEALTH"))
                .isInstanceOf(MultiSegmentLfiException.class);
        assertThatThrownBy(() -> new SegmentedBankAccount("a1", "BAD-IBAN", "ADCB01", "ten-sme", LfiCustomerSegment.SME, "p1", "Name", "AED"))
                .isInstanceOf(MultiSegmentLfiException.class);
    }
}
