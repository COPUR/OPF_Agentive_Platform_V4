package com.xbank.opf.party.infrastructure.adapter.in.web;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xbank.opf.party.application.service.MultiSegmentLfiService;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryMultiSegmentLfiAdapter;
import com.xbank.opf.party.infrastructure.config.PartyCapacityConfig;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OPF-76")})
@WebMvcTest(controllers = {MultiSegmentLfiController.class})
@Import({
        ApiSecurityConfig.class,
        InMemoryMultiSegmentLfiAdapter.class,
        MultiSegmentLfiControllerWebMvcTest.MultiSegmentWebTestConfig.class
})
class MultiSegmentLfiControllerWebMvcTest {

    @TestConfiguration
    static class MultiSegmentWebTestConfig {
        @Bean
        MultiSegmentLfiService multiSegmentLfiService(
                InMemoryMultiSegmentLfiAdapter adapter,
                PartyModuleProperties properties
        ) {
            return new PartyCapacityConfig().multiSegmentLfiService(adapter, properties);
        }
    }

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final String THUMBPRINT = MtlsCertificateBindingValidator.computeX5tS256(
            "opf-76-webmvc-cert".getBytes(StandardCharsets.UTF_8));

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private Jwt buildToken(String tokenValue, String audience, String identityType, String scope, String azp) {
        return Jwt.withTokenValue(tokenValue)
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "sub-" + tokenValue)
                .claim("aud", List.of(audience))
                .claim("identity_type", identityType)
                .claim("scope", scope)
                .claim("azp", azp)
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
    }

    @Test
    void registersSegmentTenantsDiscoversCorporateEndpointAndIsolatesSegmentedAccountsThroughSecurityChain() throws Exception {
        given(jwtDecoder.decode("ops-tenant"))
                .willReturn(buildToken("ops-tenant", "opf-internal-api", "INTERNAL_OPERATOR", "internal:tenant.manage", "ops-console"));
        given(jwtDecoder.decode("tpp-aisp"))
                .willReturn(buildToken("tpp-aisp", "opf-open-finance-api", "TPP", "openfinance:accounts.read", "tpp-client-76"));
        given(jwtDecoder.decode("fte-user"))
                .willReturn(buildToken("fte-user", "opf-internal-api", "AGENT_FTE", "internal:tenant.manage", "fte-worker"));

        // 1. Unauthenticated -> 401
        mockMvc.perform(get("/open-banking/v3.1/discovery/tenants")
                        .param("lfiCode", "XBANKAE")
                        .param("iban", "AE440330000019876543210"))
                .andExpect(status().isUnauthorized());

        // 2. Non-operator roles refused on tenant management -> 403
        mockMvc.perform(post("/internal/sca/multi-segment/tenants")
                        .header("Authorization", "Bearer fte-user")
                        .header("Idempotency-Key", "idem-fte-1")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "tenantId": "ten-ret",
                                  "lfiCode": "XBANKAE",
                                  "segment": "RETAIL",
                                  "apiHubBaseUri": "https://retail.hub.xbank.ae/open-finance/v2.1"
                                }
                                """))
                .andExpect(status().isForbidden());

        // 3. Operator registers RETAIL and CORPORATE tenants + idempotent replay
        String retailTenantJson = """
                {
                  "tenantId": "ten-xb-retail",
                  "lfiCode": "XBANKAE",
                  "segment": "RETAIL",
                  "apiHubBaseUri": "https://retail.hub.xbank.ae/open-finance/v2.1"
                }
                """;
        mockMvc.perform(post("/internal/sca/multi-segment/tenants")
                        .header("Authorization", "Bearer ops-tenant")
                        .header("Idempotency-Key", "idem-xb-ret")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(retailTenantJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.duplicate").value(false));

        mockMvc.perform(post("/internal/sca/multi-segment/tenants")
                        .header("Authorization", "Bearer ops-tenant")
                        .header("Idempotency-Key", "idem-xb-ret")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(retailTenantJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true));

        mockMvc.perform(post("/internal/sca/multi-segment/tenants")
                        .header("Authorization", "Bearer ops-tenant")
                        .header("Idempotency-Key", "idem-xb-corp")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "tenantId": "ten-xb-corp",
                                  "lfiCode": "XBANKAE",
                                  "segment": "CORPORATE",
                                  "apiHubBaseUri": "https://corporate.hub.xbank.ae/open-finance/v2.1"
                                }
                                """))
                .andExpect(status().isCreated());

        // 4. Operator seeds one RETAIL account and one CORPORATE account for the same PSU
        mockMvc.perform(post("/internal/sca/multi-segment/accounts")
                        .header("Authorization", "Bearer ops-tenant")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "accountId": "acc-ret-1",
                                  "iban": "AE110330000011111111111",
                                  "lfiCode": "XBANKAE",
                                  "tenantId": "ten-xb-retail",
                                  "segment": "RETAIL",
                                  "psuId": "psu-dual-1",
                                  "accountHolderName": "Dual PSU Retail",
                                  "currency": "AED"
                                }
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/internal/sca/multi-segment/accounts")
                        .header("Authorization", "Bearer ops-tenant")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "accountId": "acc-corp-1",
                                  "iban": "AE440330000019876543210",
                                  "lfiCode": "XBANKAE",
                                  "tenantId": "ten-xb-corp",
                                  "segment": "CORPORATE",
                                  "psuId": "psu-dual-1",
                                  "accountHolderName": "Dual PSU Corporate Treasury",
                                  "currency": "AED"
                                }
                                """))
                .andExpect(status().isCreated());

        // 5. TPP discovers corporate IBAN across tenants -> selects CORPORATE tenant in 1 bulk query
        mockMvc.perform(get("/open-banking/v3.1/discovery/tenants")
                        .param("lfiCode", "XBANKAE")
                        .param("iban", "AE440330000019876543210")
                        .header("Authorization", "Bearer tpp-aisp")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Hot-Path-Queries", "1"))
                .andExpect(jsonPath("$.strategy").value("MULTI_TENANT_FALLBACK_SCAN"))
                .andExpect(jsonPath("$.selectedTenant.tenantId").value("ten-xb-corp"))
                .andExpect(jsonPath("$.matchedSegment").value("CORPORATE"));

        // 6. Operator creates a CORPORATE-only consent for tpp-client-76
        MvcResult consentRes = mockMvc.perform(post("/internal/sca/multi-segment/consents")
                        .header("Authorization", "Bearer ops-tenant")
                        .header("Idempotency-Key", "idem-cns-corp-1")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "lfiCode": "XBANKAE",
                                  "segment": "CORPORATE",
                                  "psuId": "psu-dual-1",
                                  "tppId": "tpp-client-76"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();

        String consentId = consentRes.getResponse().getContentAsString()
                .replaceAll(".*\"consentId\":\"([^\"]+)\".*", "$1");

        // 7. TPP queries accounts under CORPORATE consent -> ONLY corporate account returned, zero retail leak
        mockMvc.perform(get("/open-banking/v3.1/multi-segment/consents/" + consentId + "/accounts")
                        .header("Authorization", "Bearer tpp-aisp")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Hot-Path-Queries", "1"))
                .andExpect(jsonPath("$.authorisedSegment").value("CORPORATE"))
                .andExpect(jsonPath("$.accounts.length()").value(1))
                .andExpect(jsonPath("$.accounts[0].accountId").value("acc-corp-1"));

        // 8. Cross-segment override attempt (?segment=RETAIL) fails closed -> 403
        mockMvc.perform(get("/open-banking/v3.1/multi-segment/consents/" + consentId + "/accounts")
                        .param("segment", "RETAIL")
                        .header("Authorization", "Bearer tpp-aisp")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CROSS_SEGMENT_ACCESS_DENIED"));
    }
}
