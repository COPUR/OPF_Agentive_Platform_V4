package com.xbank.opf.acl.infrastructure.adapter.out;

import com.xbank.opf.acl.application.port.in.ProviderLoanCommand;
import com.xbank.opf.acl.domain.model.BaaSProviderBusinessException;
import com.xbank.opf.acl.domain.model.BaaSProviderTechnicalException;
import com.xbank.opf.acl.domain.model.ProviderLoan;
import com.xbank.opf.acl.domain.port.out.BaaSProviderLoanPort;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;

@Component
public class BaaSProviderLoanAdapter implements BaaSProviderLoanPort {

    @Override
    public ProviderLoan fetchLoan(ProviderLoanCommand command) {
        if (command.loanId().startsWith("DENY")) {
            throw new BaaSProviderBusinessException("BAAS_LOAN_POLICY_REJECTED", "Loan contract closed or policy denied");
        }
        if (command.loanId().startsWith("TIMEOUT")) {
            throw new BaaSProviderTechnicalException("BAAS_LOAN_TIMEOUT", "BaaS loan API timed out");
        }
        return new ProviderLoan(command.loanId(), "AUTO_FINANCE_MURABAHA", new BigDecimal("48500.00"), "AED", Instant.now());
    }
}
