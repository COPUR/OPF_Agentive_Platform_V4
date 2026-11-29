package com.xbank.opf.acl.application.service;

import com.xbank.opf.acl.application.port.in.ProviderPaymentCommand;
import com.xbank.opf.acl.application.port.in.ProviderPaymentResult;
import com.xbank.opf.acl.application.port.in.SubmitProviderPaymentUseCase;
import com.xbank.opf.acl.domain.model.AclEvidenceEvent;
import com.xbank.opf.acl.domain.model.BaaSProviderBusinessException;
import com.xbank.opf.acl.domain.model.BaaSProviderTechnicalException;
import com.xbank.opf.acl.domain.model.ProviderPayment;
import com.xbank.opf.acl.domain.port.out.AclAuditPort;
import com.xbank.opf.acl.domain.port.out.BaaSProviderPaymentPort;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Service
public class ProviderPaymentService implements SubmitProviderPaymentUseCase {

    private final BaaSProviderPaymentPort providerPaymentPort;
    private final AclAuditPort auditPort;
    private final ConcurrentMap<String, IdempotentSubmission> idempotencyStore = new ConcurrentHashMap<>();

    public ProviderPaymentService(
            BaaSProviderPaymentPort providerPaymentPort,
            AclAuditPort auditPort
    ) {
        this.providerPaymentPort = Objects.requireNonNull(providerPaymentPort, "providerPaymentPort is required");
        this.auditPort = Objects.requireNonNull(auditPort, "auditPort is required");
    }

    @Override
    public ProviderPaymentResult submitPayment(ProviderPaymentCommand command) {
        Objects.requireNonNull(command, "ProviderPaymentCommand is required");

        IdempotentSubmission previous = idempotencyStore.get(command.idempotencyKey());
        if (previous != null) {
            if (!previous.fingerprint().equals(command.payloadFingerprint())) {
                AclEvidenceEvent conflictEvidence = AclEvidenceEvent.paymentDenied(
                        command,
                        "IDEMPOTENCY_KEY_CONFLICT",
                        "Idempotency key reused with conflicting payment payload"
                );
                auditPort.record(conflictEvidence);
                return ProviderPaymentResult.businessRejected(
                        "IDEMPOTENCY_KEY_CONFLICT",
                        "Idempotency key reused with conflicting payment payload",
                        conflictEvidence
                );
            }
            AclEvidenceEvent replayEvidence = AclEvidenceEvent.paymentSubmitted(
                    command,
                    "IDEMPOTENCY_CACHE",
                    "Idempotent replay returned existing BaaS provider payment"
            );
            auditPort.record(replayEvidence);
            return ProviderPaymentResult.submitted(previous.payment(), replayEvidence);
        }

        try {
            ProviderPayment payment = providerPaymentPort.submitPayment(command);
            idempotencyStore.putIfAbsent(
                    command.idempotencyKey(),
                    new IdempotentSubmission(command.payloadFingerprint(), payment)
            );
            AclEvidenceEvent evidence = AclEvidenceEvent.paymentSubmitted(
                    command,
                    "BAAS_PROVIDER",
                    "BaaS provider payment submission succeeded"
            );
            auditPort.record(evidence);
            return ProviderPaymentResult.submitted(payment, evidence);
        } catch (BaaSProviderBusinessException exception) {
            AclEvidenceEvent evidence = AclEvidenceEvent.paymentDenied(
                    command,
                    exception.errorCode(),
                    exception.getMessage()
            );
            auditPort.record(evidence);
            return ProviderPaymentResult.businessRejected(
                    exception.errorCode(),
                    exception.getMessage(),
                    evidence
            );
        } catch (BaaSProviderTechnicalException exception) {
            AclEvidenceEvent evidence = AclEvidenceEvent.paymentUnavailable(
                    command,
                    exception.errorCode(),
                    exception.getMessage()
            );
            auditPort.record(evidence);
            return ProviderPaymentResult.technicalUnavailable(
                    exception.errorCode(),
                    exception.getMessage(),
                    evidence
            );
        }
    }

    private record IdempotentSubmission(String fingerprint, ProviderPayment payment) {
    }
}
