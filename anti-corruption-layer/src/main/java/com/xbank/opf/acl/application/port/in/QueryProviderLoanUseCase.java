package com.xbank.opf.acl.application.port.in;

public interface QueryProviderLoanUseCase {
    ProviderLoanResult queryLoan(ProviderLoanCommand command);
}
