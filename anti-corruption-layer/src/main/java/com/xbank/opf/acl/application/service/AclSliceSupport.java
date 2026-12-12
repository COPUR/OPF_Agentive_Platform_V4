package com.xbank.opf.acl.application.service;

import com.xbank.opf.acl.domain.model.AclEvidenceEvent;
import com.xbank.opf.acl.domain.model.AclEvidenceOutcome;
import com.xbank.opf.acl.domain.model.AclTraceContext;
import com.xbank.opf.acl.domain.model.BaaSProviderBusinessException;
import com.xbank.opf.acl.domain.model.BaaSProviderTechnicalException;
import com.xbank.opf.acl.domain.port.out.AclAuditPort;

import java.util.function.BiFunction;
import java.util.function.Supplier;

final class AclSliceSupport {

    private AclSliceSupport() {
    }

    static <T, R> R execute(
            AclAuditPort auditPort,
            String resourceId,
            String consentId,
            String tppId,
            AclTraceContext traceContext,
            String okReason,
            String okMessage,
            Supplier<T> call,
            BiFunction<T, AclEvidenceEvent, R> onSuccess,
            BiFunction<BaaSProviderBusinessException, AclEvidenceEvent, R> onBusinessRejection,
            BiFunction<BaaSProviderTechnicalException, AclEvidenceEvent, R> onTechnicalUnavailable
    ) {
        try {
            T value = call.get();
            AclEvidenceEvent evidence = AclEvidenceEvent.sliceEvent(
                    AclEvidenceOutcome.PERMITTED, resourceId, consentId, tppId, traceContext, "BAAS_PROVIDER", okReason, okMessage
            );
            auditPort.record(evidence);
            return onSuccess.apply(value, evidence);
        } catch (BaaSProviderBusinessException ex) {
            AclEvidenceEvent evidence = AclEvidenceEvent.sliceEvent(
                    AclEvidenceOutcome.BUSINESS_REJECTED, resourceId, consentId, tppId, traceContext, "POLICY", ex.errorCode(), ex.getMessage()
            );
            auditPort.record(evidence);
            return onBusinessRejection.apply(ex, evidence);
        } catch (BaaSProviderTechnicalException ex) {
            AclEvidenceEvent evidence = AclEvidenceEvent.sliceEvent(
                    AclEvidenceOutcome.TECHNICAL_UNAVAILABLE, resourceId, consentId, tppId, traceContext, "BAAS_PROVIDER", ex.errorCode(), ex.getMessage()
            );
            auditPort.record(evidence);
            return onTechnicalUnavailable.apply(ex, evidence);
        }
    }
}
