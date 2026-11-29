package com.xbank.opf.acl.infrastructure.adapter.in.web;

import com.xbank.opf.acl.application.port.in.ProviderPaymentResult;
import com.xbank.opf.acl.application.port.in.ProviderPaymentStatus;
import com.xbank.opf.acl.application.service.ProviderPaymentService;
import com.xbank.opf.acl.infrastructure.adapter.in.web.ProviderPaymentAclController.ProviderPaymentRequest;
import com.xbank.opf.acl.infrastructure.adapter.out.BaaSProviderPaymentAdapter;
import com.xbank.opf.acl.infrastructure.adapter.out.StructuredAclAuditAdapter;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class ProviderPaymentAclControllerTest {

    private final ProviderPaymentAclController controller = new ProviderPaymentAclController(
            new ProviderPaymentService(
                    new BaaSProviderPaymentAdapter(Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ZoneOffset.UTC)),
                    new StructuredAclAuditAdapter()
            )
    );

    @Test
    void returns201CreatedForAcceptedPaymentSubmission() {
        ResponseEntity<ProviderPaymentResult> response = controller.submitProviderPayment(
                new ProviderPaymentRequest("pay-201", "ACC-001", "AE070331234567890123456", new BigDecimal("75.00"), "AED"),
                "idem-201", "consent-1", "tpp-1", "int-1", "trace-1", 1764410400L
        );

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(ProviderPaymentStatus.SUBMITTED, response.getBody().status());
    }

    @Test
    void returns422UnprocessableEntityForBusinessRejectionAnd503ForTechnicalOutage() {
        ResponseEntity<ProviderPaymentResult> denied = controller.submitProviderPayment(
                new ProviderPaymentRequest("pay-422", "DENY-001", "AE070331234567890123456", new BigDecimal("75.00"), "AED"),
                "idem-422", "consent-1", "tpp-1", "int-1", "trace-1", 1764410400L
        );
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, denied.getStatusCode());
        assertNotNull(denied.getBody());
        assertEquals(ProviderPaymentStatus.BUSINESS_REJECTED, denied.getBody().status());

        ResponseEntity<ProviderPaymentResult> unavailable = controller.submitProviderPayment(
                new ProviderPaymentRequest("pay-503", "TIMEOUT-001", "AE070331234567890123456", new BigDecimal("75.00"), "AED"),
                "idem-503", "consent-1", "tpp-1", "int-1", "trace-1", 1764410400L
        );
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unavailable.getStatusCode());
        assertNotNull(unavailable.getBody());
        assertEquals(ProviderPaymentStatus.TECHNICAL_UNAVAILABLE, unavailable.getBody().status());
    }
}
