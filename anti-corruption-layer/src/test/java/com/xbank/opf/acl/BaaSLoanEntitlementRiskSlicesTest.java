package com.xbank.opf.acl;

import com.xbank.opf.acl.application.port.in.ProviderEntitlementCommand;
import com.xbank.opf.acl.application.port.in.ProviderEntitlementResult;
import com.xbank.opf.acl.application.port.in.ProviderLoanCommand;
import com.xbank.opf.acl.application.port.in.ProviderLoanResult;
import com.xbank.opf.acl.application.port.in.ProviderRiskCommand;
import com.xbank.opf.acl.application.port.in.ProviderRiskResult;
import com.xbank.opf.acl.application.service.ProviderEntitlementService;
import com.xbank.opf.acl.application.service.ProviderLoanService;
import com.xbank.opf.acl.application.service.ProviderRiskService;
import com.xbank.opf.acl.domain.model.AclEvidenceEvent;
import com.xbank.opf.acl.domain.model.AclSliceStatus;
import com.xbank.opf.acl.domain.port.out.AclAuditPort;
import com.xbank.opf.acl.infrastructure.adapter.in.web.ProviderEntitlementAclController;
import com.xbank.opf.acl.infrastructure.adapter.in.web.ProviderLoanAclController;
import com.xbank.opf.acl.infrastructure.adapter.in.web.ProviderRiskAclController;
import com.xbank.opf.acl.infrastructure.adapter.out.BaaSProviderEntitlementAdapter;
import com.xbank.opf.acl.infrastructure.adapter.out.BaaSProviderLoanAdapter;
import com.xbank.opf.acl.infrastructure.adapter.out.BaaSProviderRiskAdapter;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BaaSLoanEntitlementRiskSlicesTest {

    @Test
    void loanSliceHandlesPermittedBusinessRejectedAndUnavailableWithAuditEvents() {
        List<AclEvidenceEvent> recorded = new ArrayList<>();
        AclAuditPort auditPort = recorded::add;
        ProviderLoanService service = new ProviderLoanService(new BaaSProviderLoanAdapter(), auditPort);
        ProviderLoanAclController controller = new ProviderLoanAclController(service);

        ResponseEntity<ProviderLoanResult> ok = controller.queryLoan(
                "LOAN-9001", "consent-1", "tpp-1", "int-1", "00-trace-1", 10L
        );
        assertEquals(HttpStatus.OK, ok.getStatusCode());
        assertNotNull(ok.getBody());
        assertEquals(AclSliceStatus.PERMITTED, ok.getBody().status());
        assertEquals("AED", ok.getBody().currency());
        assertTrue(ok.getBody().outstandingBalance().compareTo(BigDecimal.ZERO) > 0);

        ResponseEntity<ProviderLoanResult> denied = controller.queryLoan(
                "DENY-9002", "consent-1", "tpp-1", "int-2", "00-trace-2", 11L
        );
        assertEquals(HttpStatus.FORBIDDEN, denied.getStatusCode());
        assertEquals(AclSliceStatus.BUSINESS_REJECTED, denied.getBody().status());

        ResponseEntity<ProviderLoanResult> timeout = controller.queryLoan(
                "TIMEOUT-9003", "consent-1", "tpp-1", "int-3", "00-trace-3", 12L
        );
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, timeout.getStatusCode());
        assertEquals(AclSliceStatus.TECHNICAL_UNAVAILABLE, timeout.getBody().status());
        assertEquals(3, recorded.size());

        assertThrows(IllegalArgumentException.class, () -> new ProviderLoanCommand("", "c", "t", "i", "tr", 0));
    }

    @Test
    void entitlementSliceVerifiesScopesAndRejectsRevokedSubjects() {
        List<AclEvidenceEvent> recorded = new ArrayList<>();
        AclAuditPort auditPort = recorded::add;
        ProviderEntitlementService service = new ProviderEntitlementService(new BaaSProviderEntitlementAdapter(), auditPort);
        ProviderEntitlementAclController controller = new ProviderEntitlementAclController(service);

        ResponseEntity<ProviderEntitlementResult> ok = controller.queryEntitlement(
                "SUBJ-101", "consent-2", "tpp-1", "int-4", "00-trace-4", 13L
        );
        assertEquals(HttpStatus.OK, ok.getStatusCode());
        assertEquals(AclSliceStatus.PERMITTED, ok.getBody().status());
        assertTrue(ok.getBody().scopes().contains("READ_LOANS"));
        assertFalse(ok.getBody().scopes().isEmpty());

        ResponseEntity<ProviderEntitlementResult> revoked = controller.queryEntitlement(
                "REVOKED-102", "consent-2", "tpp-1", "int-5", "00-trace-5", 14L
        );
        assertEquals(HttpStatus.FORBIDDEN, revoked.getStatusCode());
        assertEquals(AclSliceStatus.BUSINESS_REJECTED, revoked.getBody().status());

        ResponseEntity<ProviderEntitlementResult> timeout = controller.queryEntitlement(
                "TIMEOUT-103", "consent-2", "tpp-1", "int-6", "00-trace-6", 15L
        );
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, timeout.getStatusCode());
        assertEquals(AclSliceStatus.TECHNICAL_UNAVAILABLE, timeout.getBody().status());
        assertEquals(3, recorded.size());

        assertThrows(IllegalArgumentException.class, () -> new ProviderEntitlementCommand("s", "", "t", "i", "tr", 0));
    }

    @Test
    void riskSliceEvaluatesScoreThresholdsAndHandlesFailures() {
        List<AclEvidenceEvent> recorded = new ArrayList<>();
        AclAuditPort auditPort = recorded::add;
        ProviderRiskService service = new ProviderRiskService(new BaaSProviderRiskAdapter(), auditPort);
        ProviderRiskAclController controller = new ProviderRiskAclController(service);

        ResponseEntity<ProviderRiskResult> lowRisk = controller.evaluateRisk(
                new ProviderRiskCommand("ACC-100", new BigDecimal("2500.00"), "AED", "consent-3", "tpp-1", "int-7", "00-trace-7", 16L)
        );
        assertEquals(HttpStatus.OK, lowRisk.getStatusCode());
        assertEquals(AclSliceStatus.PERMITTED, lowRisk.getBody().status());
        assertEquals("LOW", lowRisk.getBody().riskBand());

        ResponseEntity<ProviderRiskResult> blocked = controller.evaluateRisk(
                new ProviderRiskCommand("BLOCK-999", new BigDecimal("500000.00"), "AED", "consent-3", "tpp-1", "int-8", "00-trace-8", 17L)
        );
        assertEquals(HttpStatus.FORBIDDEN, blocked.getStatusCode());
        assertEquals(AclSliceStatus.BUSINESS_REJECTED, blocked.getBody().status());
        assertEquals("HIGH", blocked.getBody().riskBand());

        ResponseEntity<ProviderRiskResult> unavailable = controller.evaluateRisk(
                new ProviderRiskCommand("TIMEOUT-777", new BigDecimal("100.00"), "AED", "consent-3", "tpp-1", "int-9", "00-trace-9", 18L)
        );
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unavailable.getStatusCode());
        assertEquals(AclSliceStatus.TECHNICAL_UNAVAILABLE, unavailable.getBody().status());
        assertEquals(3, recorded.size());

        assertThrows(
                IllegalArgumentException.class,
                () -> new ProviderRiskCommand("ACC-1", BigDecimal.ZERO, "AED", "c", "t", "i", "tr", 0)
        );
    }
}
