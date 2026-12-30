package com.xbank.opf.party.application.service;

import com.xbank.opf.party.domain.model.ConsentStateException;
import com.xbank.opf.party.domain.model.VrpBillPayment;
import com.xbank.opf.party.domain.model.VrpFeatureDisabledException;
import com.xbank.opf.party.domain.model.VrpIdempotencyConflictException;
import com.xbank.opf.party.domain.model.VrpLimitExceededException;
import com.xbank.opf.party.domain.model.VrpMandate;
import com.xbank.opf.party.domain.model.VrpPaymentNotFoundException;
import com.xbank.opf.party.domain.model.VrpPaymentStatus;
import com.xbank.opf.party.domain.model.VrpStateConflictException;
import com.xbank.opf.party.domain.port.out.VrpRepositoryPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryVrpRepositoryAdapter;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OF-J2")})
class VrpBillingServiceTest {

    private ConsentManagementService consentService;
    private InMemoryVrpRepositoryAdapter vrpRepository;
    private VrpBillingService vrpService;
    private String authorizedConsentId;

    @BeforeEach
    void setUp() {
        consentService = new ConsentManagementService(new InMemoryConsentRepository(), 15);
        vrpRepository = new InMemoryVrpRepositoryAdapter();
        vrpService = new VrpBillingService(consentService, vrpRepository, 50, true);

        var consent = consentService.createConsent("payments", Duration.ofMinutes(15));
        authorizedConsentId = consentService.authorizeConsent(consent.consentId()).consentId();
    }

    @Test
    void enforcesKillSwitchAndInvalidMandateInputs() {
        VrpBillingService disabled = new VrpBillingService(consentService, vrpRepository, 50, false);
        assertThatThrownBy(() -> disabled.getMandate(authorizedConsentId))
                .isInstanceOf(VrpFeatureDisabledException.class);

        assertThatThrownBy(() -> new VrpBillingService(consentService, vrpRepository, 0, true))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> vrpService.registerMandate(
                authorizedConsentId,
                new BigDecimal("600.00"),
                new BigDecimal("500.00"),
                "AED",
                Set.of("DEWA")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("periodicLimitAmount");

        assertThatThrownBy(() -> vrpService.registerMandate(
                authorizedConsentId,
                new BigDecimal("100.00"),
                new BigDecimal("500.00"),
                "EURO",
                Set.of("DEWA")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ISO 4217");
    }

    @Test
    void handlesIdempotencyConflictsCurrencyMismatchAndDuplicateMandates() {
        VrpMandate mandate = vrpService.registerMandate(
                authorizedConsentId,
                new BigDecimal("300.00"),
                new BigDecimal("600.00"),
                "AED",
                Set.of("DEWA")
        );
        assertThat(mandate.creditorAllowList()).containsExactly("DEWA");

        assertThatThrownBy(() -> vrpService.registerMandate(
                authorizedConsentId,
                new BigDecimal("300.00"),
                new BigDecimal("600.00"),
                "AED",
                Set.of("DEWA")))
                .isInstanceOf(VrpStateConflictException.class);

        VrpBillPayment first = vrpService.submitBillPayment(
                authorizedConsentId, "k-1", "dewa", "INV-1", new BigDecimal("120.00"), "aed");
        assertThat(first.status()).isEqualTo(VrpPaymentStatus.SETTLED);
        assertThat(first.creditorId()).isEqualTo("DEWA");

        assertThatThrownBy(() -> vrpService.submitBillPayment(
                authorizedConsentId, "k-1", "dewa", "INV-1", new BigDecimal("125.00"), "AED"))
                .isInstanceOf(VrpIdempotencyConflictException.class);

        assertThatThrownBy(() -> vrpService.submitBillPayment(
                authorizedConsentId, "k-2", "DEWA", "INV-2", new BigDecimal("10.00"), "USD"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("currency");

        assertThatThrownBy(() -> vrpService.submitBillPayment(
                authorizedConsentId, "k-3", "DEWA", "INV-3", new BigDecimal("350.00"), "AED"))
                .isInstanceOf(VrpLimitExceededException.class);
    }

    @Test
    void preventsRefundOrDisputeBeforeHitlAndEnforcesOwnershipAndOptimisticCas() {
        vrpService.registerMandate(
                authorizedConsentId,
                new BigDecimal("250.00"),
                new BigDecimal("400.00"),
                "AED",
                Set.of("DEWA")
        );

        VrpBillPayment pendingHitl = vrpService.submitBillPayment(
                authorizedConsentId, "k-hitl", "NEW_TELCO", "B-7", new BigDecimal("200.00"), "AED");
        assertThat(pendingHitl.status()).isEqualTo(VrpPaymentStatus.AWAITING_HITL);

        assertThatThrownBy(() -> vrpService.refundPayment(authorizedConsentId, pendingHitl.paymentId()))
                .isInstanceOf(VrpStateConflictException.class);
        assertThatThrownBy(() -> vrpService.disputePayment(authorizedConsentId, pendingHitl.paymentId(), "test"))
                .isInstanceOf(VrpStateConflictException.class);

        VrpBillPayment settledHitl = vrpService.approveNewCreditorHitl(pendingHitl.paymentId(), "ops-reviewer");
        assertThat(settledHitl.status()).isEqualTo(VrpPaymentStatus.SETTLED);

        assertThatThrownBy(() -> vrpService.approveNewCreditorHitl(pendingHitl.paymentId(), "ops-reviewer"))
                .isInstanceOf(VrpStateConflictException.class);

        var otherConsent = consentService.createConsent("payments", Duration.ofMinutes(15));
        String otherConsentId = consentService.authorizeConsent(otherConsent.consentId()).consentId();
        assertThatThrownBy(() -> vrpService.refundPayment(otherConsentId, settledHitl.paymentId()))
                .isInstanceOf(VrpPaymentNotFoundException.class);

        VrpBillPayment refunded = vrpService.refundPayment(authorizedConsentId, settledHitl.paymentId());
        assertThat(refunded.status()).isEqualTo(VrpPaymentStatus.REFUNDED);
        assertThat(vrpService.getMandate(authorizedConsentId).spentInPeriod()).isEqualByComparingTo("0.00");

        assertThatThrownBy(() -> vrpService.disputePayment(authorizedConsentId, settledHitl.paymentId(), "after refund"))
                .isInstanceOf(VrpStateConflictException.class);
    }

    @Test
    void rejectsConcurrentCasConflictBeforeSettlingPayment() {
        VrpRepositoryPort staleCasRepo = new InMemoryVrpRepositoryAdapter() {
            @Override
            public boolean compareAndSetMandate(VrpMandate updated, long expectedVersion) {
                return false;
            }
        };
        VrpBillingService service = new VrpBillingService(consentService, staleCasRepo, 10, true);
        service.registerMandate(
                authorizedConsentId,
                new BigDecimal("100.00"),
                new BigDecimal("200.00"),
                "AED",
                Set.of("DEWA")
        );

        assertThatThrownBy(() -> service.submitBillPayment(
                authorizedConsentId, "k-cas", "DEWA", "B-CAS", new BigDecimal("50.00"), "AED"))
                .isInstanceOf(VrpStateConflictException.class)
                .hasMessageContaining("Concurrent");
        assertThat(staleCasRepo.findPaymentsByConsent(authorizedConsentId, 10)).isEmpty();
    }

    @Test
    void revokingConsentBlocksSubsequentReads() {
        vrpService.registerMandate(
                authorizedConsentId,
                new BigDecimal("100.00"),
                new BigDecimal("200.00"),
                "AED",
                Set.of("DEWA")
        );
        consentService.revokeConsent(authorizedConsentId);

        assertThatThrownBy(() -> vrpService.listPayments(authorizedConsentId))
                .isInstanceOf(ConsentStateException.class);
    }
}
