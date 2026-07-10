package com.xbank.opf.acl.infrastructure.adapter.out;

import com.xbank.opf.acl.application.port.in.ProviderAccountQueryCommand;
import com.xbank.opf.acl.domain.model.BaaSProviderBusinessException;
import com.xbank.opf.acl.domain.model.BaaSProviderTechnicalException;
import com.xbank.opf.acl.domain.model.ProviderAccount;
import com.xbank.opf.acl.domain.port.out.BaaSProviderAccountPort;
import com.xbank.opf.acl.domain.port.out.CoreBankingPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class BaaSProviderAdapter implements CoreBankingPort, BaaSProviderAccountPort {

    private static final Logger log = LoggerFactory.getLogger(BaaSProviderAdapter.class);

    @Override
    public ProviderAccount fetchAccount(ProviderAccountQueryCommand command) {
        if (command.accountId().startsWith("DENY")) {
            throw new BaaSProviderBusinessException(
                    "BAAS_ACCOUNT_POLICY_REJECTED",
                    "BaaS provider rejected account access for business policy"
            );
        }
        if (command.accountId().startsWith("TIMEOUT")) {
            throw new BaaSProviderTechnicalException(
                    "BAAS_PROVIDER_TIMEOUT",
                    "BaaS provider account API timed out"
            );
        }

        log.info(
                "acl_provider_account_query traceId={} interactionId={} epoch={} accountId={}",
                command.traceId(),
                command.interactionId(),
                command.epoch(),
                command.accountId()
        );
        return ProviderAccount.currentAccount(
                command.accountId(),
                "baas-account-" + command.accountId(),
                "AED",
                Instant.now()
        );
    }

    /**
     * Translates Open Finance account requests into the BaaS provider API shape.
     */
    @Override
    public String executeProviderAccountQuery(String accountId) {
        ProviderAccountQueryCommand command = new ProviderAccountQueryCommand(
                accountId,
                "compatibility-consent",
                "compatibility-tpp",
                "compatibility-interaction",
                "compatibility-trace",
                0
        );
        fetchAccount(command);
        return "SUCCESS_200_OK";
    }
}
