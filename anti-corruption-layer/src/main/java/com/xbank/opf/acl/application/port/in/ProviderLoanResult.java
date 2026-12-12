package com.xbank.opf.acl.application.port.in;

import com.xbank.opf.acl.domain.model.AclEvidenceEvent;
import com.xbank.opf.acl.domain.model.AclSliceStatus;
import com.xbank.opf.acl.domain.model.ProviderLoan;

import java.math.BigDecimal;

public record ProviderLoanResult(
        AclSliceStatus status,
        String loanId,
        String productType,
        BigDecimal outstandingBalance,
        String currency,
        String errorCode,
        String message,
        AclEvidenceEvent evidence
) {
    public static ProviderLoanResult permitted(ProviderLoan loan, AclEvidenceEvent evidence) {
        return new ProviderLoanResult(
                AclSliceStatus.PERMITTED,
                loan.loanId(),
                loan.productType(),
                loan.outstandingBalance(),
                loan.currency(),
                null,
                "Provider loan lookup succeeded",
                evidence
        );
    }

    public static ProviderLoanResult failure(AclSliceStatus status, String loanId, String errorCode, String message, AclEvidenceEvent evidence) {
        return new ProviderLoanResult(status, loanId, null, BigDecimal.ZERO, null, errorCode, message, evidence);
    }
}
