package com.xbank.opf.party.infrastructure.bdd;

import static org.assertj.core.api.Assertions.assertThat;

import com.xbank.opf.party.application.service.MultiSegmentLfiService;
import com.xbank.opf.party.domain.model.LfiCustomerSegment;
import com.xbank.opf.party.domain.model.LfiSegmentTenant;
import com.xbank.opf.party.domain.model.MultiSegmentLfiException;
import com.xbank.opf.party.domain.model.SegmentBoundConsent;
import com.xbank.opf.party.domain.model.SegmentedAccountsQueryResult;
import com.xbank.opf.party.domain.model.SegmentedBankAccount;
import com.xbank.opf.party.domain.model.TenantDiscoveryResult;
import com.xbank.opf.party.domain.model.TenantDiscoveryStrategy;
import com.xbank.opf.party.domain.model.TenantRegistrationReceipt;
import com.xbank.opf.party.infrastructure.adapter.in.web.MultiSegmentLfiController;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryMultiSegmentLfiAdapter;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

public class Opf76MultiSegmentLfiStepDefinitions {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-31T19:00:00Z");
    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final String THUMBPRINT = MtlsCertificateBindingValidator.computeX5tS256(
            "opf-76-bdd-cert".getBytes(StandardCharsets.UTF_8));

    private static final AtomicReference<MultiSegmentLfiService> ACTIVE_SERVICE = new AtomicReference<>();
    private static final AtomicReference<Jwt> ACTIVE_JWT = new AtomicReference<>();

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import(ApiSecurityConfig.class)
    static class BddMultiSegmentSecurityConfig {
        @Bean
        MultiSegmentLfiController multiSegmentLfiController() {
            return new MultiSegmentLfiController(ACTIVE_SERVICE.get());
        }

        @Bean
        JwtDecoder jwtDecoder() {
            return token -> ACTIVE_JWT.get();
        }
    }

    private InMemoryMultiSegmentLfiAdapter adapter;
    private MultiSegmentLfiService service;
    private TenantDiscoveryResult discoveryResult;
    private SegmentBoundConsent activeConsent;
    private SegmentedAccountsQueryResult accountsResult;
    private final List<TenantRegistrationReceipt> registrationReceipts = new ArrayList<>();
    private MultiSegmentLfiException capturedError;
    private int lastHttpStatus;

    private void initEmptyRegistry() {
        this.adapter = new InMemoryMultiSegmentLfiAdapter();
        this.service = new MultiSegmentLfiService(
                adapter,
                5,
                200,
                5000,
                5000,
                50,
                30L,
                true,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
        this.discoveryResult = null;
        this.activeConsent = null;
        this.accountsResult = null;
        this.registrationReceipts.clear();
        this.capturedError = null;
        this.lastHttpStatus = 0;
    }

    @Given("LFI {string} has an empty multi-segment tenant registry")
    public void givenEmptyTenantRegistry(String lfiCode) {
        assertThat(lfiCode).isNotBlank();
        initEmptyRegistry();
    }

    @Given("LFI {string} runs active API Hub tenants for segments {string} with segmented accounts for PSU {string}")
    public void givenMultiSegmentTenantsAndAccounts(String lfiCode, String csvSegments, String psuId) {
        initEmptyRegistry();
        Map<LfiCustomerSegment, String> sampleIbans = Map.of(
                LfiCustomerSegment.RETAIL, "AE110330000011111111111",
                LfiCustomerSegment.SME, "AE220330000012222222222",
                LfiCustomerSegment.CORPORATE, "AE440330000019876543210"
        );
        for (String rawSeg : csvSegments.split(",")) {
            LfiCustomerSegment seg = LfiCustomerSegment.parse(rawSeg);
            String slug = seg.name().toLowerCase(Locale.ROOT);
            String tenantId = "ten-" + lfiCode.toLowerCase(Locale.ROOT) + "-" + slug;
            String base = "https://" + slug + ".hub.xbank.ae/open-finance/v2.1";
            service.registerSegmentTenant(
                    "idem-seed-" + tenantId,
                    new LfiSegmentTenant(
                            tenantId,
                            lfiCode,
                            seg,
                            base,
                            base + "/cop/verify",
                            base + "/aisp/accounts",
                            true,
                            FIXED_NOW
                    )
            );
            service.registerSegmentedAccount(new SegmentedBankAccount(
                    "acc-" + slug + "-01",
                    sampleIbans.get(seg),
                    lfiCode,
                    tenantId,
                    seg,
                    psuId,
                    "XBank " + seg.name() + " Account",
                    "AED"
            ));
        }
    }

    @When("a TPP discovers Confirmation of Payee and AISP endpoints for corporate IBAN {string} at LFI {string} without a segment hint")
    public void whenTppDiscoversWithoutHint(String iban, String lfiCode) {
        discoveryResult = service.discoverAccountTenant(lfiCode, iban, Optional.empty());
    }

    @Then("tenant discovery uses strategy {string} trying tenants {string} in {int} bulk query")
    public void thenDiscoveryUsesFallbackInSingleBulkQuery(String expectedStrategy, String csvTriedTenants, int expectedQueries) {
        assertThat(discoveryResult).isNotNull();
        assertThat(discoveryResult.strategy()).isEqualTo(TenantDiscoveryStrategy.valueOf(expectedStrategy));
        assertThat(discoveryResult.triedTenants()).containsExactlyElementsOf(Arrays.asList(csvTriedTenants.split(",")));
        assertThat(discoveryResult.hotPathQueryCount()).isEqualTo(expectedQueries);
    }

    @Then("the selected tenant is {string} for segment {string} with CoP endpoint {string}")
    public void thenSelectedTenantMatches(String expectedTenantId, String expectedSegment, String expectedCopUri) {
        assertThat(discoveryResult.selectedTenant().tenantId()).isEqualTo(expectedTenantId);
        assertThat(discoveryResult.matchedSegment()).isEqualTo(LfiCustomerSegment.parse(expectedSegment));
        assertThat(discoveryResult.copEndpointUri()).isEqualTo(expectedCopUri);
    }

    @When("a TPP discovers endpoints for corporate IBAN {string} at LFI {string} with explicit segment hint {string}")
    public void whenTppDiscoversWithHint(String iban, String lfiCode, String segmentHint) {
        discoveryResult = service.discoverAccountTenant(lfiCode, iban, Optional.of(LfiCustomerSegment.parse(segmentHint)));
    }

    @Then("tenant discovery uses strategy {string} selecting {string} in {int} bulk query")
    public void thenDirectDiscoveryMatches(String expectedStrategy, String expectedTenantId, int expectedQueries) {
        assertThat(discoveryResult.strategy()).isEqualTo(TenantDiscoveryStrategy.valueOf(expectedStrategy));
        assertThat(discoveryResult.selectedTenant().tenantId()).isEqualTo(expectedTenantId);
        assertThat(discoveryResult.triedTenants()).containsExactly(expectedTenantId);
        assertThat(discoveryResult.hotPathQueryCount()).isEqualTo(expectedQueries);
    }

    @Given("TPP {string} holds an authorised {string} segment consent for PSU {string} at LFI {string}")
    public void givenTppHoldsSegmentConsent(String tppId, String segmentName, String psuId, String lfiCode) {
        activeConsent = service.createSegmentConsent(
                "idem-cns-" + segmentName.toLowerCase(Locale.ROOT),
                lfiCode,
                LfiCustomerSegment.parse(segmentName),
                psuId,
                tppId
        );
    }

    @When("TPP {string} requests accounts under that segment consent")
    public void whenTppRequestsAccountsUnderSegmentConsent(String tppId) {
        accountsResult = service.queryAuthorisedSegmentAccounts(activeConsent.consentId(), tppId, Optional.empty());
    }

    @Then("only {int} account is returned and every returned account belongs strictly to segment {string} and tenant {string}")
    public void thenOnlyAuthorisedSegmentAccountsReturned(int expectedCount, String expectedSegment, String expectedTenantId) {
        assertThat(accountsResult).isNotNull();
        assertThat(accountsResult.accounts()).hasSize(expectedCount);
        LfiCustomerSegment seg = LfiCustomerSegment.parse(expectedSegment);
        assertThat(accountsResult.accounts()).allMatch(a -> a.segment() == seg && a.tenantId().equals(expectedTenantId));
    }

    @When("TPP {string} attempts to override that consent to read {string} segment accounts")
    public void whenTppAttemptsCrossSegmentOverride(String tppId, String overrideSegment) {
        try {
            service.queryAuthorisedSegmentAccounts(
                    activeConsent.consentId(),
                    tppId,
                    Optional.of(LfiCustomerSegment.parse(overrideSegment))
            );
        } catch (MultiSegmentLfiException ex) {
            this.capturedError = ex;
        }
    }

    @Then("segment account access fails closed with HTTP status {int} and error code {string}")
    public void thenSegmentAccountAccessFailsClosed(int expectedStatus, String expectedCode) {
        assertThat(capturedError).isNotNull();
        assertThat(capturedError.httpStatus()).isEqualTo(expectedStatus);
        assertThat(capturedError.errorCode()).isEqualTo(expectedCode);
    }

    @When("an invalid segment tenant registration with blank LFI code or non-HTTPS endpoint is submitted")
    public void whenInvalidTenantRegistrationSubmitted() {
        try {
            service.registerSegmentTenant(
                    "idem-invalid-ten",
                    new LfiSegmentTenant(
                            "ten-bad",
                            "   ",
                            LfiCustomerSegment.RETAIL,
                            "http://insecure.hub.example",
                            "http://insecure.hub.example/cop",
                            "http://insecure.hub.example/accounts",
                            true,
                            FIXED_NOW
                    )
            );
        } catch (MultiSegmentLfiException ex) {
            this.capturedError = ex;
        }
    }

    @Then("multi-segment operation fails closed with HTTP status {int} and error code {string} and {int} tenants are stored")
    public void thenInvalidTenantFailsClosed(int expectedStatus, String expectedCode, int expectedTenants) {
        assertThat(capturedError).isNotNull();
        assertThat(capturedError.httpStatus()).isEqualTo(expectedStatus);
        assertThat(capturedError.errorCode()).isEqualTo(expectedCode);
        assertThat(adapter.tenantCount()).isEqualTo(expectedTenants);
    }

    @When("a caller with identity type {string} and scope {string} attempts to register a segment tenant over HTTP")
    public void whenUnauthorizedCallerRegistersTenantOverHttp(String identityType, String scope) throws Exception {
        ACTIVE_SERVICE.set(service);
        ACTIVE_JWT.set(Jwt.withTokenValue("ms-test-token")
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "caller-" + identityType.toLowerCase())
                .claim("aud", List.of("opf-internal-api", "opf-open-finance-api"))
                .claim("identity_type", identityType)
                .claim("scope", scope)
                .claim("azp", "client-" + identityType.toLowerCase())
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());

        try (AnnotationConfigWebApplicationContext ctx = new AnnotationConfigWebApplicationContext()) {
            ctx.setServletContext(new MockServletContext());
            ctx.register(BddMultiSegmentSecurityConfig.class);
            ctx.refresh();

            FilterChainProxy chain = ctx.getBean("springSecurityFilterChain", FilterChainProxy.class);
            MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(ctx).addFilters(chain).build();

            MvcResult res = mockMvc.perform(MockMvcRequestBuilders.post("/internal/sca/multi-segment/tenants")
                            .header("Authorization", "Bearer ms-test-token")
                            .header("Idempotency-Key", "idem-http-unauth")
                            .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "tenantId": "ten-unauth",
                                      "lfiCode": "XBANKAE",
                                      "segment": "SME",
                                      "apiHubBaseUri": "https://sme.hub.xbank.ae/open-finance/v2.1"
                                    }
                                    """))
                    .andReturn();
            this.lastHttpStatus = res.getResponse().getStatus();
        }
    }

    @Then("the tenant registration request is refused with HTTP status {int}")
    public void thenTenantRegistrationRefused(int expectedStatus) {
        assertThat(lastHttpStatus).isEqualTo(expectedStatus);
    }

    @When("an authorised operator registers the {string} API Hub tenant for LFI {string} twice with idempotency key {string}")
    public void whenOperatorRegistersTenantTwice(String segmentName, String lfiCode, String idempotencyKey) {
        LfiSegmentTenant tenant = new LfiSegmentTenant(
                "ten-xbankae-sme",
                lfiCode,
                LfiCustomerSegment.parse(segmentName),
                "https://sme.hub.xbank.ae/open-finance/v2.1",
                "https://sme.hub.xbank.ae/open-finance/v2.1/cop/verify",
                "https://sme.hub.xbank.ae/open-finance/v2.1/aisp/accounts",
                true,
                FIXED_NOW
        );
        registrationReceipts.add(service.registerSegmentTenant(idempotencyKey, tenant));
        registrationReceipts.add(service.registerSegmentTenant(idempotencyKey, tenant));
    }

    @Then("the second registration is flagged as a duplicate and LFI {string} retains exactly {int} registered tenant")
    public void thenDuplicateRegistrationVerified(String lfiCode, int expectedCount) {
        assertThat(lfiCode).isEqualTo("XBANKAE");
        assertThat(registrationReceipts).hasSize(2);
        assertThat(registrationReceipts.get(0).duplicate()).isFalse();
        assertThat(registrationReceipts.get(1).duplicate()).isTrue();
        assertThat(adapter.tenantCount()).isEqualTo(expectedCount);
    }
}
