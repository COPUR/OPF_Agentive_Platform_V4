package com.xbank.opf.cognitive.adapter.in.web;

import com.xbank.opf.cognitive.domain.port.in.FetchAccountsUseCase;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

public class OpenFinanceControllerTest {

    @Test
    @SuppressWarnings("unchecked")
    public void testGetAccounts() {
        FetchAccountsUseCase fetchAccountsUseCase = authorizationHeader -> "MOCKED_ACCOUNTS";

        OpenFinanceController controller = new OpenFinanceController(fetchAccountsUseCase);
        Map<String, Object> response = controller.getAccounts("Bearer token");
        
        assertNotNull(response);
        Map<String, Object> data = (Map<String, Object>) response.get("Data");
        assertEquals("MOCKED_ACCOUNTS", data.get("Account"));
    }
}
