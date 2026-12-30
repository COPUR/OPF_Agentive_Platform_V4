package com.xbank.opf.acl.domain.port.out;

import com.xbank.opf.acl.application.port.in.ProviderLoanCommand;
import com.xbank.opf.acl.domain.model.ProviderLoan;

public interface BaaSProviderLoanPort {
    ProviderLoan fetchLoan(ProviderLoanCommand command);
}
