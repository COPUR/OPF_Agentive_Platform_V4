package com.xbank.opf.acl.infrastructure.adapter.in.web;

import com.xbank.opf.acl.application.port.in.ProviderAccountQueryCommand;
import com.xbank.opf.acl.application.port.in.ProviderAccountQueryResult;
import com.xbank.opf.acl.application.port.in.ProviderAccountQueryStatus;
import com.xbank.opf.acl.domain.model.AclEvidenceEvent;
import com.xbank.opf.acl.domain.model.ProviderAccount;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProviderAccountAclControllerTest {

    @Test
    void mapsUseCaseStatusToHttpResponseAndPropagatesHeaders() {
        AtomicReference<ProviderAccountQueryCommand> captured = new AtomicReference<>();
        ProviderAccountAclController controller = new ProviderAccountAclController(command -> {
            captured.set(command);
            var account = ProviderAccount.currentAccount(command.accountId(), "baas-" + command.accountId(), "AED", Instant.now());
            return ProviderAccountQueryResult.permitted(account, AclEvidenceEvent.permitted(command, "BAAS_PROVIDER", "ok"));
        });

        var response = controller.queryProviderAccount(
                "ACC-1",
                "CONS-1",
                "TPP-1",
                "INT-1",
                "trace-1",
                9
        );

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("ACC-1", captured.get().accountId());
        assertEquals(9, captured.get().epoch());
        assertEquals(ProviderAccountQueryStatus.PERMITTED, response.getBody().status());
    }

    @Test
    void mapsUnavailableStatusToServiceUnavailable() {
        ProviderAccountAclController controller = new ProviderAccountAclController(command ->
                ProviderAccountQueryResult.technicalUnavailable(
                        "BAAS_PROVIDER_TIMEOUT",
                        "Provider timeout",
                        AclEvidenceEvent.unavailable(command, "BAAS_PROVIDER_TIMEOUT", "Provider timeout")
                )
        );

        var response = controller.queryProviderAccount("ACC-1", "CONS-1", "TPP-1", "INT-1", "trace-1", 1);

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
    }
}
