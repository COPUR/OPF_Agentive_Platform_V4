package com.xbank.opf.cognitive.application.service;

import com.xbank.opf.cognitive.adapter.out.security.JwtPrincipalResolverAdapter;
import com.xbank.opf.cognitive.domain.port.out.OpenFinanceWorkflowPort;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FetchAccountsServiceTest {

    @Test
    void fetchAccountsRoutesVerifiedJwtSubjectToWorkflowPort() {
        CapturingWorkflowPort workflowPort = new CapturingWorkflowPort();
        FetchAccountsService service = new FetchAccountsService(workflowPort, new JwtPrincipalResolverAdapter());
        String jwt = buildUnsignedToken("{\"sub\":\"cust-uae-7788\",\"client_id\":\"tpp-nebras\"}");

        String result = service.fetchAccounts("Bearer " + jwt);

        assertEquals("accounts-for-cust-uae-7788", result);
        assertEquals("cust-uae-7788", workflowPort.lastUserId);
    }

    @Test
    void fetchAccountsFallsBackToDeterministicOpaquePrincipalForNonJwtBearerToken() {
        CapturingWorkflowPort workflowPort = new CapturingWorkflowPort();
        FetchAccountsService service = new FetchAccountsService(workflowPort, new JwtPrincipalResolverAdapter());

        String firstResult = service.fetchAccounts("Bearer opaque-legacy-token");
        String secondResult = service.fetchAccounts("Bearer opaque-legacy-token");

        assertEquals(firstResult, secondResult);
        assertTrue(workflowPort.lastUserId.startsWith("principal:"));
        assertEquals("accounts-for-" + workflowPort.lastUserId, firstResult);
    }

    @Test
    void fetchAccountsUsesAnonymousUserWhenAuthorizationIsMissing() {
        CapturingWorkflowPort workflowPort = new CapturingWorkflowPort();
        FetchAccountsService service = new FetchAccountsService(workflowPort, new JwtPrincipalResolverAdapter());

        String result = service.fetchAccounts(null);

        assertEquals("accounts-for-anonymous-user", result);
        assertEquals("anonymous-user", workflowPort.lastUserId);
    }

    private static String buildUnsignedToken(String jsonPayload) {
        String header = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(jsonPayload.getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + ".signature";
    }

    private static class CapturingWorkflowPort implements OpenFinanceWorkflowPort {
        private String lastUserId;

        @Override
        public String fetchAccounts(String userId) {
            this.lastUserId = userId;
            return "accounts-for-" + userId;
        }
    }
}
