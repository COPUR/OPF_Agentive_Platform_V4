package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.OzoneConnectAccessContext;
import com.xbank.opf.party.domain.model.OzoneConnectAccessDecision;
import com.xbank.opf.party.domain.model.OzoneConnectAllowlistAuditRecord;
import com.xbank.opf.party.domain.model.OzoneConnectAllowlistPolicy;
import com.xbank.opf.party.domain.model.OzoneConnectSecurityValidationReport;
import com.xbank.opf.party.domain.model.OzoneConnectSecurityValidationRequest;
import java.util.List;

/**
 * Inbound application port for evaluating mandatory Nebras API Hub egress IP allowlisting
 * and executing idempotent production Security Validation (penetration test) tests 1-4 (OPF-141).
 */
public interface EvaluateOzoneConnectNetworkPolicyUseCase {

    OzoneConnectAllowlistPolicy policy();

    boolean isProtectedOzoneConnectPath(String requestPath);

    OzoneConnectAccessDecision evaluateAccess(OzoneConnectAccessContext context);

    OzoneConnectSecurityValidationReport runSecurityValidation(OzoneConnectSecurityValidationRequest request);

    List<OzoneConnectAllowlistAuditRecord> getRecentAuditTrail(int requestedLimit);

    String currentAuditHeadHash();

    boolean verifyAuditIntegrity();
}
