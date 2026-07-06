package com.xbank.opf.acl.infrastructure.adapter.out;

import com.xbank.opf.acl.domain.port.out.CoreBankingPort;
import org.springframework.stereotype.Component;

@Component
public class BaaSProviderAdapter implements CoreBankingPort {

    /**
     * Translates Open Finance account requests into the BaaS provider API shape.
     */
    public String executeProviderAccountQuery(String accountId) {
        System.out.println("Translating GET /accounts to BaaS provider request...");
        System.out.println("<executeBaaSProviderAccountQuery>...</executeBaaSProviderAccountQuery>");
        return "SUCCESS_200_OK";
    }
}
