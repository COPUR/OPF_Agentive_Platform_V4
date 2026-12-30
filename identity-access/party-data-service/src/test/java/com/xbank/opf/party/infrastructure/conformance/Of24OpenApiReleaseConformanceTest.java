package com.xbank.opf.party.infrastructure.conformance;

import com.xbank.opf.party.application.service.ConformanceReleaseService;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.infrastructure.adapter.in.web.Of24ConformanceController;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConformanceRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * OPF-31 (OF-24): Spec-driven Al Tareq conformance & buddy-testing suite verifying
 * Nebras releases (R2, v2.1, v2.2) and OpenAPI 3.1 contract parity in CI.
 */
@Tags({@Tag("mvp"), @Tag("mvp2"), @Tag("mvp3"), @Tag("conformance"), @Tag("OPF-31")})
@WebMvcTest(controllers = {Of24ConformanceController.class})
@Import({
        ApiSecurityConfig.class,
        InMemoryConsentRepository.class,
        InMemoryConformanceRepositoryAdapter.class,
        Of24OpenApiReleaseConformanceTest.ConformanceTestConfig.class
})
class Of24OpenApiReleaseConformanceTest {

    @TestConfiguration
    static class ConformanceTestConfig {
        @Bean
        ConsentManagementService consentManagementService(InMemoryConsentRepository repository) {
            return new ConsentManagementService(repository, 15);
        }

        @Bean
        ConformanceReleaseService conformanceReleaseService(InMemoryConformanceRepositoryAdapter repository) {
            return new ConformanceReleaseService(repository, 50, true);
        }
    }

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final String THUMBPRINT = MtlsCertificateBindingValidator.computeX5tS256(
            "opf-of24-conformance-cert".getBytes(StandardCharsets.UTF_8));

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RequestMappingHandlerMapping handlerMapping;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @ParameterizedTest
    @ValueSource(strings = {"R2", "v2.1", "v2.2"})
    void executesConformanceAndBuddyTestingPerSpecRelease(String specRelease) throws Exception {
        String token = "tpp-conformance-" + specRelease;
        given(jwtDecoder.decode(token)).willReturn(Jwt.withTokenValue(token)
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "tpp-buddy-1")
                .claim("aud", List.of("opf-developer-api"))
                .claim("identity_type", "TPP")
                .claim("scope", "portal:tpp.apply")
                .claim("azp", "buddy-runner")
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());

        mockMvc.perform(post("/portal/sandbox/conformance/run")
                        .header("Authorization", "Bearer " + token)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .header("Idempotency-Key", "conf-idem-" + specRelease)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "specRelease": "%s",
                                  "mode": "CONTRACT_AND_BUDDY",
                                  "tppOrganisationId": "dir-bdsp-01"
                                }
                                """.formatted(specRelease)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.specRelease").value(specRelease))
                .andExpect(jsonPath("$.status").value("PASSED"))
                .andExpect(jsonPath("$.contractPathsVerified").isNumber());

        mockMvc.perform(get("/portal/sandbox/conformance/runs")
                        .header("Authorization", "Bearer " + token)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());
    }

    @Test
    void rejectsUnsupportedReleaseWithBadRequestAndVerifiesOpenApi31ConformancePaths() throws Exception {
        String token = "tpp-conformance-invalid";
        given(jwtDecoder.decode(token)).willReturn(Jwt.withTokenValue(token)
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "tpp-buddy-1")
                .claim("aud", List.of("opf-developer-api"))
                .claim("identity_type", "TPP")
                .claim("scope", "portal:tpp.apply")
                .claim("azp", "buddy-runner")
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());

        mockMvc.perform(post("/portal/sandbox/conformance/run")
                        .header("Authorization", "Bearer " + token)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .header("Idempotency-Key", "conf-idem-bad")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "specRelease": "v99.0",
                                  "mode": "CONTRACT_AND_BUDDY",
                                  "tppOrganisationId": "dir-bdsp-01"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CONFORMANCE_REQUEST"));

        Path openApi = Path.of("../../docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        if (!Files.exists(openApi)) {
            openApi = Path.of("docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        }
        String spec = Files.readString(openApi);
        assertThat(spec).contains("/portal/sandbox/conformance/run:");
        assertThat(spec).contains("/portal/sandbox/conformance/runs:");

        boolean runMapped = handlerMapping.getHandlerMethods().keySet().stream()
                .anyMatch(info -> info.getPatternValues().contains("/portal/sandbox/conformance/run"));
        assertThat(runMapped).isTrue();
    }
}
