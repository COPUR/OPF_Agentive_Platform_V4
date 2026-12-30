package com.xbank.opf.acl.application.service;

import com.xbank.opf.acl.application.port.in.ProviderLoanCommand;
import com.xbank.opf.acl.application.port.in.ProviderLoanResult;
import com.xbank.opf.acl.application.port.in.QueryProviderLoanUseCase;
import com.xbank.opf.acl.domain.model.AclSliceStatus;
import com.xbank.opf.acl.domain.port.out.AclAuditPort;
import com.xbank.opf.acl.domain.port.out.BaaSProviderLoanPort;
import org.springframework.stereotype.Service;

import java.util.Objects;

@Service
public class ProviderLoanService implements QueryProviderLoanUseCase {

    private final BaaSProviderLoanPort providerLoanPort;
    private final AclAuditPort auditPort;

    public ProviderLoanService(BaaSProviderLoanPort providerLoanPort, AclAuditPort auditPort) {
        this.providerLoanPort = Objects.requireNonNull(providerLoanPort, "providerLoanPort is required");
        this.auditPort = Objects.requireNonNull(auditPort, "auditPort is required");
    }

    @Override
    public ProviderLoanResult queryLoan(ProviderLoanCommand command) {
        Objects.requireNonNull(command, "ProviderLoanCommand is required");
        return AclSliceSupport.execute(
                auditPort,
                command.loanId(),
                command.consentId(),
                command.tppId(),
                command.traceContext(),
                "LOAN_PERMITTED",
                "Provider loan lookup succeeded",
                () -> providerLoanPort.fetchLoan(command),
                ProviderLoanResult::permitted,
                (ex, ev) -> ProviderLoanResult.failure(AclSliceStatus.BUSINESS_REJECTED, command.loanId(), ex.errorCode(), ex.getMessage(), ev),
                (ex, ev) -> ProviderLoanResult.failure(AclSliceStatus.TECHNICAL_UNAVAILABLE, command.loanId(), ex.errorCode(), ex.getMessage(), ev)
        );
    }
}
