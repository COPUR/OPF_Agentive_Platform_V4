package com.xbank.opf.acl.infrastructure.adapter.out;

import com.xbank.opf.acl.application.port.in.ProviderPaymentCommand;
import com.xbank.opf.acl.domain.model.BaaSProviderBusinessException;
import com.xbank.opf.acl.domain.model.BaaSProviderTechnicalException;
import com.xbank.opf.acl.domain.model.ProviderPayment;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BaaSProviderPaymentAdapterTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-11-29T10:00:00Z");

    private final BaaSProviderPaymentAdapter adapter = new BaaSProviderPaymentAdapter(
            Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
    );

    @Test
    void submitsValidPaymentAndReturnsProviderReference() {
        ProviderPayment payment = adapter.submitPayment(command("ACC-100", "AE070331234567890123456"));

        assertEquals("pay-42", payment.paymentId());
        assertEquals("baas-pay-pay-42", payment.providerReference());
        assertEquals("ACCEPTED_SETTLEMENT_IN_PROCESS", payment.providerState());
        assertEquals(FIXED_NOW, payment.submittedAt());
    }

    @Test
    void throwsBusinessExceptionForDeniedSourceOrDestination() {
        BaaSProviderBusinessException ex1 = assertThrows(
                BaaSProviderBusinessException.class,
                () -> adapter.submitPayment(command("DENY-ACC", "AE070331234567890123456"))
        );
        assertEquals("BAAS_PAYMENT_POLICY_REJECTED", ex1.errorCode());

        BaaSProviderBusinessException ex2 = assertThrows(
                BaaSProviderBusinessException.class,
                () -> adapter.submitPayment(command("ACC-100", "DENY-IBAN"))
        );
        assertEquals("BAAS_PAYMENT_POLICY_REJECTED", ex2.errorCode());
    }

    @Test
    void throwsTechnicalExceptionOnProviderTimeout() {
        BaaSProviderTechnicalException ex = assertThrows(
                BaaSProviderTechnicalException.class,
                () -> adapter.submitPayment(command("TIMEOUT-ACC", "AE070331234567890123456"))
        );
        assertEquals("BAAS_PAYMENT_TIMEOUT", ex.errorCode());
    }

    private static ProviderPaymentCommand command(String sourceAccount, String destinationIban) {
        return new ProviderPaymentCommand(
                "pay-42",
                "idem-42",
                sourceAccount,
                destinationIban,
                new BigDecimal("200.00"),
                "AED",
                "consent-42",
                "tpp-42",
                "int-42",
                "trace-42",
                1764410400L
        );
    }
}
