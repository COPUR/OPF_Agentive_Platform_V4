package com.xbank.opf.acl.infrastructure.adapter.out;

import com.xbank.opf.acl.application.port.in.ProviderAccountQueryCommand;
import com.xbank.opf.acl.domain.model.BaaSProviderBusinessException;
import com.xbank.opf.acl.domain.model.BaaSProviderTechnicalException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BaaSProviderAdapterTest {

    private final BaaSProviderAdapter adapter = new BaaSProviderAdapter();

    @Test
    void mapsBaaSProviderAccountToOpenFinanceDomainAccount() {
        var account = adapter.fetchAccount(command("ACC-123"));

        assertEquals("ACC-123", account.accountId());
        assertEquals("baas-account-ACC-123", account.providerReference());
        assertEquals("AED", account.currency());
        assertFalse(account.silverCopy());
    }

    @Test
    void exposesCompatibilityMethodForOlderCoreBankingPort() {
        assertEquals("SUCCESS_200_OK", adapter.executeProviderAccountQuery("ACC-123"));
    }

    @Test
    void convertsProviderBusinessRejectionIntoDomainException() {
        var exception = assertThrows(
                BaaSProviderBusinessException.class,
                () -> adapter.fetchAccount(command("DENY-123"))
        );

        assertEquals("BAAS_ACCOUNT_POLICY_REJECTED", exception.errorCode());
    }

    @Test
    void convertsProviderTimeoutIntoDomainException() {
        var exception = assertThrows(
                BaaSProviderTechnicalException.class,
                () -> adapter.fetchAccount(command("TIMEOUT-123"))
        );

        assertEquals("BAAS_PROVIDER_TIMEOUT", exception.errorCode());
    }

    private ProviderAccountQueryCommand command(String accountId) {
        return new ProviderAccountQueryCommand(
                accountId,
                "CONS-1",
                "TPP-1",
                "INT-1",
                "trace-1",
                1
        );
    }
}
