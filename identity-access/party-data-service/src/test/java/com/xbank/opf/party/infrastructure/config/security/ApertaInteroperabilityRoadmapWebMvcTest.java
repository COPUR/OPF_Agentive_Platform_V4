package com.xbank.opf.party.infrastructure.config.security;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xbank.opf.party.application.port.in.ManageApertaInteroperabilityRoadmapUseCase;
import com.xbank.opf.party.infrastructure.adapter.in.web.ApertaInteroperabilityRoadmapController;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryApertaDesignNoteStoreAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryApertaRoadmapAuditAdapter;
import com.xbank.opf.party.infrastructure.config.PartyCapacityConfig;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * OPF-77 WebMvc HTTP security, RBAC separation, idempotency, and fail-closed specification gate tests
 * for Project Aperta cross-border Open Finance interoperability roadmap governance endpoints.
 */
@WebMvcTest(controllers = {
        ApertaInteroperabilityRoadmapController.class
})
@Import({
        ApiSecurityConfig.class,
        ApertaInteroperabilityRoadmapWebMvcTest.TestBeans.class
})
@TestPropertySource(properties = {
        "opf.aperta-roadmap.enabled=true",
        "opf.aperta-roadmap.specification-status=ANNOUNCED_NO_PUBLIC_TECHNICAL_SPEC",
        "opf.aperta-roadmap.implementation-enabled=false",
        "opf.aperta-roadmap.participating-jurisdictions[0]=AE-CBUAE",
        "opf.aperta-roadmap.participating-jurisdictions[1]=HK-HKMA",
        "opf.aperta-roadmap.participating-jurisdictions[2]=GB-FCA",
        "opf.aperta-roadmap.participating-jurisdictions[3]=BR-BCB",
        "opf.security.require-mtls-header-binding=true"
})
class ApertaInteroperabilityRoadmapWebMvcTest {

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";

    @TestConfiguration
    static class TestBeans {
        @Bean
        InMemoryApertaDesignNoteStoreAdapter apertaNoteStore() {
            return new InMemoryApertaDesignNoteStoreAdapter();
        }

        @Bean
        InMemoryApertaRoadmapAuditAdapter apertaAuditAdapter() {
            return new InMemoryApertaRoadmapAuditAdapter();
        }

        @Bean
        ManageApertaInteroperabilityRoadmapUseCase manageApertaInteroperabilityRoadmapUseCase(
                PartyModuleProperties properties,
                InMemoryApertaDesignNoteStoreAdapter noteStore,
                InMemoryApertaRoadmapAuditAdapter auditAdapter
        ) {
            return new PartyCapacityConfig().manageApertaInteroperabilityRoadmapUseCase(
                    properties, noteStore, auditAdapter
            );
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void enforcesAuthRbacIdempotencyAndNoPublicSpecificationNoImplementationGateOverHttp() throws Exception {
        byte[] opCert = "internal-operator-aperta-mtls-cert".getBytes(StandardCharsets.UTF_8);
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256(opCert);

        String designNotePayload = """
                {
                  "cardId": "OPF-77",
                  "title": "Project Aperta Cross-Border Open Finance Interoperability Design Note",
                  "sourcePublicationUrl": "https://centralbank.ae/en/news-and-publications/publications/cbuae-annual-reports/central-bank-annual-report-2025/",
                  "participatingJurisdictions": ["AE-CBUAE", "HK-HKMA", "GB-FCA", "BR-BCB"],
                  "mappings": [
                    {
                      "dimension": "CONSENT",
                      "crossBorderDifference": "Jurisdiction-specific consent lifecycles, purpose codes, and revocation propagation",
                      "opfExtensionPoint": "identity-access/party-data-service :: ManageConsentUseCase & EnforceConsentScopeUseCase",
                      "adapterBoundaryContract": "CrossBorderConsentFederationPort isolated from domestic ConsentRepositoryPort",
                      "bianServiceDomain": "Customer Agreement / Consent Control Record"
                    },
                    {
                      "dimension": "IDENTITY",
                      "crossBorderDifference": "GLEIF LEI / vLEI SME credentials and OpenID Federation across national trust directories",
                      "opfExtensionPoint": "identity-access/party-data-service :: ManageTrustFrameworkDcrUseCase & SoftwareStatementVerifierPort",
                      "adapterBoundaryContract": "VerifiableLeiTrustAnchorPort alongside Nebras Trust Framework SSA verifier",
                      "bianServiceDomain": "Party Authentication & Directory Entry Control Record"
                    },
                    {
                      "dimension": "PAYMENT_INITIATION",
                      "crossBorderDifference": "Cross-border FX quote locking, trade-finance settlement windows, and multi-currency clearing",
                      "opfExtensionPoint": "identity-access/party-data-service :: BindPaymentInitiationConsentUseCase & ManageFxRemittanceUseCase + mediator-layer Outbox/Saga",
                      "adapterBoundaryContract": "Transactional Outbox + Temporal Saga into anti-corruption-layer BaaS payment ports",
                      "bianServiceDomain": "Payment Initiation & Cross-Border Payment Order Control Record"
                    }
                  ]
                }
                """;

        // 1. Unauthenticated caller -> 401 Unauthorized
        mockMvc.perform(post("/internal/sca/roadmap/aperta/design-notes")
                        .header("Idempotency-Key", "idem-http-aperta-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(designNotePayload))
                .andExpect(status().isUnauthorized());

        // 2. External TPP identity -> 403 Forbidden (RBAC identity separation)
        mockMvc.perform(post("/internal/sca/roadmap/aperta/design-notes")
                        .header("Idempotency-Key", "idem-http-aperta-1")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(designNotePayload)
                        .with(tppJwt(thumbprint)))
                .andExpect(status().isForbidden());

        // 3. Authorized INTERNAL_OPERATOR registers design note -> 201 Created
        mockMvc.perform(post("/internal/sca/roadmap/aperta/design-notes")
                        .header("Idempotency-Key", "idem-http-aperta-1")
                        .header("X-FAPI-Interaction-ID", "fapi-aperta-http-001")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(designNotePayload)
                        .with(internalOperatorJwt(thumbprint)))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Idempotent-Replay", "false"))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.cardId").value("OPF-77"))
                .andExpect(jsonPath("$.implementationAuthorized").value(false))
                .andExpect(jsonPath("$.mappings.length()").value(3));

        // 4. Replaying with identical Idempotency-Key -> 200 OK with idempotentReplay=true
        mockMvc.perform(post("/internal/sca/roadmap/aperta/design-notes")
                        .header("Idempotency-Key", "idem-http-aperta-1")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(designNotePayload)
                        .with(internalOperatorJwt(thumbprint)))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotent-Replay", "true"))
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        // 5. Listing registered design notes returns bounded list
        mockMvc.perform(get("/internal/sca/roadmap/aperta/design-notes")
                        .queryParam("limit", "10")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .with(internalOperatorJwt(thumbprint)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.specificationStatus").value("ANNOUNCED_NO_PUBLIC_TECHNICAL_SPEC"))
                .andExpect(jsonPath("$.implementationEnabled").value(false));

        // 6. Refining card to start runtime implementation when no public specification exists -> 409 Conflict fail-closed
        mockMvc.perform(post("/internal/sca/roadmap/aperta/refinement-check")
                        .header("Idempotency-Key", "idem-http-aperta-refine-block")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "cardId": "OPF-77",
                                  "requestImplementationStart": true
                                }
                                """)
                        .with(internalOperatorJwt(thumbprint)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SPECIFICATION_REQUIRED_BEFORE_IMPLEMENTATION"));

        // 7. Refining card in design-only mode -> 200 OK with implementationPermitted=false
        mockMvc.perform(post("/internal/sca/roadmap/aperta/refinement-check")
                        .header("Idempotency-Key", "idem-http-aperta-refine-design")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "cardId": "OPF-77",
                                  "requestImplementationStart": false
                                }
                                """)
                        .with(internalOperatorJwt(thumbprint)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.implementationPermitted").value(false))
                .andExpect(jsonPath("$.decisionCode").value("DESIGN_NOTE_ONLY_NO_PUBLIC_SPEC"));

        // 8. Audit trail endpoint returns verified SHA-256 chain
        mockMvc.perform(get("/internal/sca/roadmap/aperta/audit-trail")
                        .queryParam("limit", "20")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .with(internalOperatorJwt(thumbprint)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chainVerified").value(true))
                .andExpect(jsonPath("$.entries").isArray());
    }

    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor tppJwt(
            String thumbprint
    ) {
        return jwt()
                .jwt(j -> j
                        .issuer(ISSUER)
                        .subject("tpp-caller-01")
                        .audience(List.of("opf-open-finance-api"))
                        .expiresAt(Instant.now().plusSeconds(600))
                        .claim("client_id", "tpp-client-01")
                        .claim("opf_identity_type", "TPP")
                        .claim("scope", "openfinance:accounts.read")
                        .claim("cnf", Map.of("x5t#S256", thumbprint)))
                .authorities(
                        new SimpleGrantedAuthority("SCOPE_openfinance:accounts.read"),
                        new SimpleGrantedAuthority("IDENTITY_TPP"));
    }

    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor internalOperatorJwt(
            String thumbprint
    ) {
        return jwt()
                .jwt(j -> j
                        .issuer(ISSUER)
                        .subject("architect-operator-01")
                        .audience(List.of("opf-internal-api"))
                        .expiresAt(Instant.now().plusSeconds(600))
                        .claim("client_id", "opf-governance-runner")
                        .claim("opf_identity_type", "INTERNAL_OPERATOR")
                        .claim("scope", "internal:consent.manage")
                        .claim("cnf", Map.of("x5t#S256", thumbprint)))
                .authorities(
                        new SimpleGrantedAuthority("SCOPE_internal:consent.manage"),
                        new SimpleGrantedAuthority("IDENTITY_INTERNAL_OPERATOR"));
    }
}
