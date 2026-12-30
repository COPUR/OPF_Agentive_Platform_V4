package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentConsentBindingAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentInitiationBindingAdapter;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PaymentInitiationConsentBindingServiceInputValidationTest {

    private static final Instant BASE_TIME = Instant.parse("2026-12-30T10:00:00Z");

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private PaymentInitiationConsentBindingService service;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, fixedClock, Duration.ofMinutes(30));
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        service = new PaymentInitiationConsentBindingService(consentRepository, bindingAdapter, auditAdapter, fixedClock);
    }

    @Test
    void rejectsMalformedIdentifiersIbanCurrencyScaleAndAmountCeilingWithAuditAndZeroStateCorruption() {
        Consent consent = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        // 1. Invalid consentId (path traversal / invalid chars)
        PaymentConsentBindingException badConsentId = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        "../consent-evil", "idem-val-01", "AE070331234567890123456",
                        new BigDecimal("100.00"), "AED", "tpp-1", "../consent-evil", "ix-val-01")));
        assertEquals("INVALID_CONSENT_ID", badConsentId.reasonCode());
        assertNotNull(badConsentId.auditId());

        // 2. Invalid Idempotency-Key (whitespace / injection / length > 128)
        PaymentConsentBindingException badIdemSpace = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        consent.consentId(), "idem key with space", "AE070331234567890123456",
                        new BigDecimal("100.00"), "AED", "tpp-1", consent.consentId(), "ix-val-02")));
        assertEquals("INVALID_IDEMPOTENCY_KEY", badIdemSpace.reasonCode());

        PaymentConsentBindingException badIdemLong = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        consent.consentId(), "k".repeat(129), "AE070331234567890123456",
                        new BigDecimal("100.00"), "AED", "tpp-1", consent.consentId(), "ix-val-03")));
        assertEquals("INVALID_IDEMPOTENCY_KEY", badIdemLong.reasonCode());

        // 3. Invalid X-FAPI-Interaction-ID (CRLF injection)
        PaymentConsentBindingException badIx = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        consent.consentId(), "idem-val-04", "AE070331234567890123456",
                        new BigDecimal("100.00"), "AED", "tpp-1", consent.consentId(), "ix-bad\r\nX-Evil: 1")));
        assertEquals("INVALID_INTERACTION_ID", badIx.reasonCode());

        // 4. Invalid creditorAccount (not ISO 13616 IBAN)
        PaymentConsentBindingException badIban = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        consent.consentId(), "idem-val-05", "NOT-AN-IBAN",
                        new BigDecimal("100.00"), "AED", "tpp-1", consent.consentId(), "ix-val-05")));
        assertEquals("INVALID_CREDITOR_ACCOUNT", badIban.reasonCode());

        // 5. Invalid ISO-4217 currency code
        PaymentConsentBindingException badCurrency = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        consent.consentId(), "idem-val-06", "AE070331234567890123456",
                        new BigDecimal("100.00"), "ZZZ", "tpp-1", consent.consentId(), "ix-val-06")));
        assertEquals("INVALID_CURRENCY_CODE", badCurrency.reasonCode());

        // 6. Excess decimal scale for AED (2 decimals) and JPY (0 decimals)
        PaymentConsentBindingException badScaleAed = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        consent.consentId(), "idem-val-07", "AE070331234567890123456",
                        new BigDecimal("100.123"), "AED", "tpp-1", consent.consentId(), "ix-val-07")));
        assertEquals("INVALID_AMOUNT_SCALE", badScaleAed.reasonCode());

        PaymentConsentBindingException badScaleJpy = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        consent.consentId(), "idem-val-08", "AE070331234567890123456",
                        new BigDecimal("100.5"), "JPY", "tpp-1", consent.consentId(), "ix-val-08")));
        assertEquals("INVALID_AMOUNT_SCALE", badScaleJpy.reasonCode());

        // 7. Amount exceeding single-payment ceiling (10,000,000.00)
        PaymentConsentBindingException overLimit = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        consent.consentId(), "idem-val-09", "AE070331234567890123456",
                        new BigDecimal("10000000.01"), "AED", "tpp-1", consent.consentId(), "ix-val-09")));
        assertEquals("AMOUNT_EXCEEDS_LIMIT", overLimit.reasonCode());

        // Zero state corruption: consent is still unconsumed, so a valid request succeeds!
        assertTrue(bindingAdapter.findByConsentId(consent.consentId()).isEmpty());
        PaymentInitiationReceipt receipt = service.initiatePayment(new PaymentInitiationBindingRequest(
                consent.consentId(), "idem-val-10", "  ae070331234567890123456  ",
                new BigDecimal("125.50"), "aed", "tpp-1", consent.consentId(), "ix-val-10"));
        assertFalse(receipt.idempotentReplay());
        assertEquals("AE070331234567890123456", receipt.creditorAccount());
        assertEquals("AED", receipt.currency());

        List<PaymentConsentBindingAuditRecord> consentAudits = auditAdapter.findByConsentId(consent.consentId());
        assertEquals(9, consentAudits.size());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.GRANTED, consentAudits.get(8).outcome());
    }

    @Test
    void acceptsThreeDecimalCurrencyLikeBhdAndZeroDecimalCurrencyLikeJpy() {
        Consent bhdConsent = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(bhdConsent.consentId());
        PaymentInitiationReceipt bhdReceipt = service.initiatePayment(new PaymentInitiationBindingRequest(
                bhdConsent.consentId(), "idem-bhd-01", "BH67BMAG00001299123456",
                new BigDecimal("50.125"), "BHD", "tpp-1", bhdConsent.consentId(), "ix-bhd-01"));
        assertEquals("BHD", bhdReceipt.currency());
        assertEquals(0, new BigDecimal("50.125").compareTo(bhdReceipt.amount()));

        Consent jpyConsent = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(jpyConsent.consentId());
        PaymentInitiationReceipt jpyReceipt = service.initiatePayment(new PaymentInitiationBindingRequest(
                jpyConsent.consentId(), "idem-jpy-01", "AE070331234567890123456",
                new BigDecimal("5000"), "JPY", "tpp-1", jpyConsent.consentId(), "ix-jpy-01"));
        assertEquals("JPY", jpyReceipt.currency());
    }
}
